// Package server es el servidor TCP de la red local: saludo, emparejamiento y sesión cifrada con el teléfono.
// Solo acepta conexiones de direcciones privadas o locales y no abre nada hacia Internet.
package server

import (
	"crypto/ecdh"
	"encoding/base64"
	"encoding/binary"
	"encoding/hex"
	"encoding/json"
	"io"
	"net"
	"sync"
	"time"

	"ncidock/internal/dockcrypto"
	"ncidock/internal/i18n"
	"ncidock/internal/registry"
	"ncidock/internal/wire"
)

// Backend responde a las órdenes del teléfono y construye la instantánea.
type Backend interface {
	Snapshot() wire.Snapshot
	Handle(cmd wire.ClientCommand, reply func(wire.ServerMessage))
}

type Server struct {
	Reg      *registry.Registry
	Backend  Backend
	MacName  func() string
	Say      func(lang, text string) string // texto en el idioma del teléfono
	Log      func(format string, args ...any)
	OnPeers  func()
	OnPaired func(name string)

	mu    sync.Mutex
	peers map[*peer]struct{}
	ln    net.Listener
}

func (s *Server) logf(f string, a ...any) {
	if s.Log != nil {
		s.Log(f, a...)
	}
}

func (s *Server) say(lang, t string) string {
	if s.Say != nil {
		return s.Say(lang, t)
	}
	return t
}

// Listen abre el puerto en todas las interfaces (el filtro de direcciones se aplica al aceptar).
func (s *Server) Listen(addr string) error {
	ln, err := net.Listen("tcp", addr)
	if err != nil {
		return err
	}
	go s.Serve(ln)
	return nil
}

// maxPeers acota las conexiones simultáneas (un teléfono usa una; el resto es margen para reconexiones).
const maxPeers = 64

func (s *Server) Addr() net.Addr { s.mu.Lock(); defer s.mu.Unlock(); return s.ln.Addr() }

func (s *Server) Serve(ln net.Listener) {
	s.mu.Lock()
	s.ln = ln
	s.peers = map[*peer]struct{}{}
	s.mu.Unlock()
	for {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		if !isLocal(c.RemoteAddr()) {
			c.Close()
			continue
		}
		p := &peer{s: s, c: c, connectedAt: time.Now()}
		s.mu.Lock()
		if len(s.peers) >= maxPeers { // tope: un equipo de la red no puede agotar memoria ni descriptores abriendo miles de conexiones
			s.mu.Unlock()
			c.Close()
			continue
		}
		s.peers[p] = struct{}{}
		s.mu.Unlock()
		go p.run()
	}
}

func (s *Server) Close() {
	s.mu.Lock()
	if s.ln != nil {
		s.ln.Close()
	}
	for p := range s.peers {
		p.c.Close()
	}
	s.mu.Unlock()
}

func isLocal(a net.Addr) bool {
	t, ok := a.(*net.TCPAddr)
	if !ok {
		return false
	}
	ip := t.IP
	return ip.IsLoopback() || ip.IsPrivate() || ip.IsLinkLocalUnicast()
}

func (s *Server) ConnectedDevices() []string {
	s.mu.Lock()
	defer s.mu.Unlock()
	seen := map[string]bool{}
	var out []string
	for p := range s.peers {
		if p.authenticated && !seen[p.deviceID] {
			seen[p.deviceID] = true
			out = append(out, p.deviceID)
		}
	}
	return out
}

// Disconnect corta las conexiones de un dispositivo revocado o sustituido.
func (s *Server) Disconnect(id string) {
	s.mu.Lock()
	var kill []*peer
	for p := range s.peers {
		if p.deviceID == id {
			kill = append(kill, p)
		}
	}
	s.mu.Unlock()
	for _, p := range kill {
		p.c.Close()
	}
}

// BroadcastSnapshot envía la instantánea a todos los teléfonos autenticados.
func (s *Server) BroadcastSnapshot() {
	snap := s.Backend.Snapshot()
	snap.Normalize()
	msg := wire.Marshal(wire.ServerMessage{Type: "snapshot", Snapshot: &snap})
	s.mu.Lock()
	var list []*peer
	for p := range s.peers {
		if p.authenticated {
			list = append(list, p)
		}
	}
	s.mu.Unlock()
	for _, p := range list {
		p.enforceTrust()
		p.sendEncrypted(msg)
	}
}

// EnforceTrust corta las sesiones cuyo permiso acaba de vencer.
func (s *Server) EnforceTrust() {
	s.mu.Lock()
	var list []*peer
	for p := range s.peers {
		if p.authenticated {
			list = append(list, p)
		}
	}
	s.mu.Unlock()
	for _, p := range list {
		p.enforceTrust()
	}
}

type phase int

const (
	phaseInitial phase = iota
	phasePairing
	phaseSession
	phaseClosed
)

type peer struct {
	s             *Server
	c             net.Conn
	wmu           sync.Mutex
	phase         phase
	deviceID      string
	authenticated bool
	sealer        *dockcrypto.Sealer
	opener        *dockcrypto.Opener
	lang          string
	connectedAt   time.Time

	// emparejamiento en curso
	pairKey []byte
	devPub  []byte
	name    string
	model   string
}

func (p *peer) writeRaw(b []byte) {
	p.wmu.Lock()
	defer p.wmu.Unlock()
	p.writeFrameLocked(b)
}

// writeFrameLocked escribe una trama; quien llama ya tiene wmu.
func (p *peer) writeFrameLocked(b []byte) {
	var h [4]byte
	binary.BigEndian.PutUint32(h[:], uint32(len(b)))
	p.c.SetWriteDeadline(time.Now().Add(10 * time.Second))
	_, _ = p.c.Write(append(h[:], b...))
}

func (p *peer) sendJSON(o any) { p.writeRaw(wire.Marshal(o)) }

func (p *peer) sendEncrypted(plain []byte) {
	if p.sealer == nil || p.phase == phaseClosed {
		return
	}
	// Sellar y escribir bajo el mismo bloqueo: si no, dos goroutines podrían escribir el contador N+1 antes que el N
	// y el receptor (que rechaza contadores atrasados) cortaría la sesión.
	p.wmu.Lock()
	defer p.wmu.Unlock()
	p.writeFrameLocked(p.sealer.Seal(plain))
}

func (p *peer) enforceTrust() {
	dev, ok := p.s.Reg.Device(p.deviceID)
	if !ok || !dev.Trusted(p.s.Reg.Now()) {
		p.expire()
	}
}

func (p *peer) expire() {
	msg := wire.ServerMessage{Type: "expired", Message: p.s.say(p.lang, i18n.Mark("El permiso de 5 días venció. Autorízalo en el Mac."))}
	p.sendEncrypted(wire.Marshal(msg))
	p.authenticated = false
	time.AfterFunc(400*time.Millisecond, func() { p.c.Close() })
}

func (p *peer) run() {
	defer func() {
		p.phase = phaseClosed
		p.c.Close()
		p.s.mu.Lock()
		delete(p.s.peers, p)
		p.s.mu.Unlock()
		if p.authenticated {
			p.s.logf("device disconnected after=%ds", int(time.Since(p.connectedAt).Seconds()))
		}
		if p.s.OnPeers != nil {
			p.s.OnPeers()
		}
	}()
	for {
		// Sin autenticar: 10 s; ya autenticado: 50 s sin tráfico.
		d := 10 * time.Second
		if p.authenticated {
			d = 50 * time.Second
		}
		p.c.SetReadDeadline(time.Now().Add(d))
		var h [4]byte
		if _, err := io.ReadFull(p.c, h[:]); err != nil {
			return
		}
		n := int(binary.BigEndian.Uint32(h[:]))
		limit := 8 * 1024 // antes de autenticarse solo caben los mensajes pequeños del saludo
		if p.authenticated {
			limit = wire.MaxFrame
		}
		if n <= 0 || n > limit {
			return
		}
		body := make([]byte, n)
		if _, err := io.ReadFull(p.c, body); err != nil {
			return
		}
		if !p.handle(body) {
			return
		}
	}
}

func (p *peer) handle(body []byte) bool {
	switch p.phase {
	case phaseInitial:
		return p.handshake(body)
	case phasePairing:
		return p.pairConfirm(body)
	case phaseSession:
		return p.encrypted(body)
	}
	return false
}

func b64(b []byte) string { return base64.StdEncoding.EncodeToString(b) }

func (p *peer) fail(code, text string) bool {
	p.sendJSON(map[string]string{"type": "error", "code": code, "message": p.s.say(p.lang, text)})
	return false
}

func (p *peer) handshake(body []byte) bool {
	var o struct {
		Type, Lang, Name, Model string
		DevicePub, Nc, DeviceID string
	}
	var raw map[string]any
	if json.Unmarshal(body, &raw) != nil {
		return false
	}
	str := func(k string) string { v, _ := raw[k].(string); return v }
	o.Type, o.Lang, o.Name, o.Model = str("type"), str("lang"), str("name"), str("model")
	o.DevicePub, o.Nc, o.DeviceID = str("devicePub"), str("nc"), str("deviceId")
	if len(o.Lang) > 8 {
		o.Lang = o.Lang[:8]
	}
	p.lang = o.Lang
	reg := p.s.Reg
	nc, _ := base64.StdEncoding.DecodeString(o.Nc)
	if len(nc) != 16 {
		return false
	}
	switch o.Type {
	case "pair":
		devPub, err := base64.StdEncoding.DecodeString(o.DevicePub)
		if err != nil {
			return false
		}
		token := reg.CurrentToken()
		if token == nil {
			return p.fail("no_offer", i18n.Mark("No hay un código de emparejamiento vigente en el Mac."))
		}
		ns := dockcrypto.RandomBytes(16)
		shared, err := dockcrypto.SharedSecret(reg.Identity(), devPub)
		if err != nil {
			return false
		}
		p.pairKey = dockcrypto.PairingKey(shared, token, nc, ns)
		p.devPub = devPub
		p.name, p.model = wire.Truncated(o.Name, 60), wire.Truncated(o.Model, 60)
		if p.name == "" {
			p.name = "Android"
		}
		p.phase = phasePairing
		p.sendJSON(map[string]string{"type": "pair_challenge", "macPub": b64(reg.PublicKey()), "ns": b64(ns), "macName": p.s.MacName()})
		return true
	case "hello":
		dev, ok := reg.Device(o.DeviceID)
		if !ok {
			return p.fail("revoked", i18n.Mark("Este dispositivo no está autorizado en el Mac. Empareja de nuevo."))
		}
		ns := dockcrypto.RandomBytes(16)
		c2s, s2c := dockcrypto.SessionKeys(dev.Key, nc, ns)
		p.opener, p.sealer = dockcrypto.NewOpener(c2s), dockcrypto.NewSealer(s2c)
		p.deviceID = o.DeviceID
		p.phase = phaseSession
		p.sendJSON(map[string]string{"type": "hello_challenge", "ns": b64(ns)})
		return true
	}
	return false
}

func (p *peer) pairConfirm(body []byte) bool {
	var o struct{ Type, Cm string }
	if json.Unmarshal(body, &o) != nil || o.Type != "pair_confirm" {
		return false
	}
	cm, err := base64.StdEncoding.DecodeString(o.Cm)
	if err != nil {
		return false
	}
	reg := p.s.Reg
	want := dockcrypto.HMAC(p.pairKey, []byte("client"), p.devPub, reg.PublicKey())
	if !dockcrypto.ConstantTimeEqual(cm, want) {
		p.s.Reg.RecordFailedAttempt()
		return p.fail("bad_code", i18n.Mark("El código no coincide."))
	}
	id := hex.EncodeToString(dockcrypto.RandomBytes(12))
	dev := registry.Device{ID: id, Name: p.name, Model: p.model, Key: dockcrypto.DeviceKey(p.pairKey), PairedAt: reg.Now()}
	if err := reg.Add(dev); err != nil {
		p.s.logf("no se pudo guardar el dispositivo: %v", err)
		return false
	}
	sm := dockcrypto.HMAC(p.pairKey, []byte("server"), p.devPub, reg.PublicKey())
	p.sendJSON(map[string]string{"type": "pair_ok", "deviceId": id, "sm": b64(sm)})
	p.s.logf("device paired id=%s model=%s", id[:8], p.model)
	if p.s.OnPaired != nil {
		p.s.OnPaired(p.name)
	}
	time.AfterFunc(500*time.Millisecond, func() { p.c.Close() })
	return true
}

func (p *peer) encrypted(body []byte) bool {
	pt, err := p.opener.Open(body)
	if err != nil {
		return false
	}
	reg := p.s.Reg
	dev, ok := reg.Device(p.deviceID)
	if !ok {
		return false
	}
	if !dev.Trusted(reg.Now()) {
		p.expire()
		return true
	}
	if !p.authenticated {
		p.authenticated = true
		p.connectedAt = time.Now()
		reg.Touch(p.deviceID)
		p.s.logf("device connected id=%s", p.deviceID[:8])
		if p.s.OnPeers != nil {
			p.s.OnPeers()
		}
	}
	var cmd wire.ClientCommand
	if json.Unmarshal(pt, &cmd) != nil {
		return true
	}
	if cmd.Lang != "" {
		p.lang = wire.Truncated(cmd.Lang, 8)
	}
	reply := func(m wire.ServerMessage) {
		if m.Snapshot != nil {
			m.Snapshot.Normalize()
		}
		p.sendEncrypted(wire.Marshal(m))
	}
	p.s.Backend.Handle(cmd, reply)
	return true
}

// PhoneLang devuelve el idioma que informó el último teléfono conectado (vacío si no hay).
func (s *Server) PhoneLang() string {
	s.mu.Lock()
	defer s.mu.Unlock()
	for p := range s.peers {
		if p.authenticated && p.lang != "" {
			return p.lang
		}
	}
	return ""
}

var _ = ecdh.P256
