// Package mdns anuncia el servicio _ncidock._tcp en la red local (mDNS / Bonjour) para que el teléfono encuentre
// este equipo sin escribir su dirección. Solo responde a preguntas por ese servicio; no consulta nada.
package mdns

import (
	"encoding/binary"
	"errors"
	"net"
	"strings"
	"time"
)

const (
	typeA   = 1
	typePTR = 12
	typeTXT = 16
	typeSRV = 33
	typeANY = 255
)

var group = &net.UDPAddr{IP: net.IPv4(224, 0, 0, 251), Port: 5353}

type Service struct {
	Instance string // nombre visible, p. ej. «PC de Ana»
	Service  string // «_ncidock._tcp»
	Port     int
	Host     string // nombre de host sin «.local»
	IPs      func() []net.IP
}

func (s Service) full() string { return s.Instance + "." + s.Service + ".local." }

// ---- DNS mínimo ----

func putName(b []byte, name string) []byte {
	for _, label := range strings.Split(strings.TrimSuffix(name, "."), ".") {
		if label == "" {
			continue
		}
		b = append(b, byte(len(label)))
		b = append(b, label...)
	}
	return append(b, 0)
}

func putRR(b []byte, name string, typ uint16, ttl uint32, data []byte) []byte {
	b = putName(b, name)
	b = binary.BigEndian.AppendUint16(b, typ)
	b = binary.BigEndian.AppendUint16(b, 0x8001) // clase IN con «cache flush»
	b = binary.BigEndian.AppendUint32(b, ttl)
	b = binary.BigEndian.AppendUint16(b, uint16(len(data)))
	return append(b, data...)
}

// BuildResponse arma la respuesta con PTR, SRV, TXT y las direcciones A.
func (s Service) BuildResponse() []byte {
	ips := s.IPs()
	var ipv4 []net.IP
	for _, ip := range ips {
		if v4 := ip.To4(); v4 != nil {
			ipv4 = append(ipv4, v4)
		}
	}
	b := []byte{0, 0, 0x84, 0, 0, 0, 0, 3, 0, 0, 0, byte(len(ipv4))} // respuesta autoritativa; 3 respuestas + N adicionales
	// PTR no usa «cache flush».
	ptr := putName(nil, s.full())
	b = putName(b, s.Service+".local.")
	b = binary.BigEndian.AppendUint16(b, typePTR)
	b = binary.BigEndian.AppendUint16(b, 1)
	b = binary.BigEndian.AppendUint32(b, 4500)
	b = binary.BigEndian.AppendUint16(b, uint16(len(ptr)))
	b = append(b, ptr...)
	srv := binary.BigEndian.AppendUint16(nil, 0)
	srv = binary.BigEndian.AppendUint16(srv, 0)
	srv = binary.BigEndian.AppendUint16(srv, uint16(s.Port))
	srv = putName(srv, s.Host+".local.")
	b = putRR(b, s.full(), typeSRV, 120, srv)
	b = putRR(b, s.full(), typeTXT, 4500, []byte{0})
	for _, ip := range ipv4 {
		b = putRR(b, s.Host+".local.", typeA, 120, ip)
	}
	return b
}

// readName lee un nombre con compresión y devuelve la posición siguiente.
func readName(msg []byte, off int) (string, int, error) {
	var parts []string
	next, jumped := 0, false
	for hops := 0; hops < 20; hops++ {
		if off >= len(msg) {
			return "", 0, errors.New("nombre truncado")
		}
		l := int(msg[off])
		switch {
		case l == 0:
			if !jumped {
				next = off + 1
			}
			return strings.Join(parts, ".") + ".", next, nil
		case l&0xC0 == 0xC0:
			if off+1 >= len(msg) {
				return "", 0, errors.New("puntero truncado")
			}
			if !jumped {
				next = off + 2
			}
			off, jumped = int(binary.BigEndian.Uint16(msg[off:])&0x3FFF), true
		default:
			if off+1+l > len(msg) {
				return "", 0, errors.New("etiqueta truncada")
			}
			parts = append(parts, string(msg[off+1:off+1+l]))
			off += 1 + l
		}
	}
	return "", 0, errors.New("demasiados saltos")
}

// Asks dice si el mensaje es una consulta que este servicio debe contestar.
func (s Service) Asks(msg []byte) bool {
	if len(msg) < 12 || msg[2]&0x80 != 0 { // es una respuesta
		return false
	}
	qd := int(binary.BigEndian.Uint16(msg[4:]))
	off := 12
	for i := 0; i < qd; i++ {
		name, n, err := readName(msg, off)
		if err != nil || n+4 > len(msg) {
			return false
		}
		typ := binary.BigEndian.Uint16(msg[n:])
		off = n + 4
		lname := strings.ToLower(name)
		svc := strings.ToLower(s.Service + ".local.")
		if (lname == svc && (typ == typePTR || typ == typeANY)) || lname == "_services._dns-sd._udp.local." ||
			(lname == strings.ToLower(s.full()) && (typ == typeSRV || typ == typeTXT || typ == typeANY)) ||
			(lname == strings.ToLower(s.Host+".local.") && (typ == typeA || typ == typeANY)) {
			return true
		}
	}
	return false
}

// Run anuncia el servicio y contesta consultas hasta que se cierre stop.
func (s Service) Run(stop <-chan struct{}) error {
	conn, err := net.ListenMulticastUDP("udp4", nil, group)
	if err != nil {
		return err
	}
	defer conn.Close()
	go func() { <-stop; conn.Close() }()
	send := func() { _, _ = conn.WriteToUDP(s.BuildResponse(), group) }
	send()
	time.AfterFunc(time.Second, send) // el anuncio inicial se repite una vez
	buf := make([]byte, 9000)
	var last time.Time
	for {
		n, _, err := conn.ReadFromUDP(buf)
		if err != nil {
			return nil
		}
		if s.Asks(buf[:n]) && time.Since(last) > 200*time.Millisecond {
			last = time.Now()
			send()
		}
	}
}
