package mdns

import (
	"encoding/binary"
	"net"
	"testing"
)

func svc() Service {
	return Service{Instance: "PC de Ana", Service: "_ncidock._tcp", Port: 47420, Host: "pc-ana", IPs: func() []net.IP { return []net.IP{net.IPv4(192, 168, 1, 20)} }}
}

func query(name string, typ uint16) []byte {
	b := []byte{0, 0, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0}
	b = putName(b, name)
	b = binary.BigEndian.AppendUint16(b, typ)
	return binary.BigEndian.AppendUint16(b, 1)
}

func TestAnswersOnlyForItsService(t *testing.T) {
	s := svc()
	if !s.Asks(query("_ncidock._tcp.local.", typePTR)) || !s.Asks(query("_NCIDOCK._tcp.local.", typePTR)) {
		t.Fatal("debe contestar por su servicio (sin distinguir mayúsculas)")
	}
	if !s.Asks(query("PC de Ana._ncidock._tcp.local.", typeSRV)) || !s.Asks(query("pc-ana.local.", typeA)) {
		t.Fatal("SRV y A")
	}
	if s.Asks(query("_http._tcp.local.", typePTR)) || s.Asks(query("otro.local.", typeA)) {
		t.Fatal("no debe contestar por otros servicios")
	}
	if s.Asks(s.BuildResponse()) || s.Asks([]byte{1, 2}) {
		t.Fatal("ni a respuestas ni a basura")
	}
}

func TestResponseIsWellFormed(t *testing.T) {
	r := svc().BuildResponse()
	if r[2]&0x80 == 0 || binary.BigEndian.Uint16(r[6:]) != 3 || binary.BigEndian.Uint16(r[10:]) != 1 {
		t.Fatalf("cabecera: % x", r[:12])
	}
	name, off, err := readName(r, 12)
	if err != nil || name != "_ncidock._tcp.local." {
		t.Fatalf("nombre: %q %v", name, err)
	}
	if binary.BigEndian.Uint16(r[off:]) != typePTR {
		t.Fatal("primero el PTR")
	}
}
