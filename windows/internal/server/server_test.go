package server

import (
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"io"
	"net"
	"path/filepath"
	"testing"
	"time"

	"ncidock/internal/dockcrypto"
	"ncidock/internal/registry"
	"ncidock/internal/wire"
)

type fakeBackend struct{}

func (fakeBackend) Snapshot() wire.Snapshot {
	return wire.Snapshot{Seq: 1, ServerTime: registry.Now(), MacName: "PC de prueba", MacState: "awake"}
}
func (b fakeBackend) Handle(c wire.ClientCommand, reply func(wire.ServerMessage)) {
	switch c.Type {
	case "snapshot":
		s := b.Snapshot()
		reply(wire.ServerMessage{Type: "snapshot", Snapshot: &s})
	case "ping":
		reply(wire.ServerMessage{Type: "pong"})
	}
}

// Cliente que replica android/.../DockHandshake (otra implementación del mismo protocolo).
type client struct{ c net.Conn }

func (c client) write(t *testing.T, b []byte) {
	var h [4]byte
	binary.BigEndian.PutUint32(h[:], uint32(len(b)))
	if _, err := c.c.Write(append(h[:], b...)); err != nil {
		t.Fatal(err)
	}
}
func (c client) read(t *testing.T) []byte {
	c.c.SetReadDeadline(time.Now().Add(3 * time.Second))
	var h [4]byte
	if _, err := io.ReadFull(c.c, h[:]); err != nil {
		t.Fatal("lectura:", err)
	}
	b := make([]byte, binary.BigEndian.Uint32(h[:]))
	if _, err := io.ReadFull(c.c, b); err != nil {
		t.Fatal(err)
	}
	return b
}
func (c client) json(t *testing.T) map[string]any {
	var m map[string]any
	if err := json.Unmarshal(c.read(t), &m); err != nil {
		t.Fatal(err)
	}
	return m
}

func start(t *testing.T) (*Server, string) {
	reg, err := registry.Open(filepath.Join(t.TempDir(), "r.bin"))
	if err != nil {
		t.Fatal(err)
	}
	s := &Server{Reg: reg, Backend: fakeBackend{}, MacName: func() string { return "PC de prueba" }}
	if err := s.Listen("127.0.0.1:0"); err != nil {
		t.Fatal(err)
	}
	time.Sleep(50 * time.Millisecond)
	return s, s.Addr().String()
}

func dial(t *testing.T, addr string) client {
	c, err := net.Dial("tcp", addr)
	if err != nil {
		t.Fatal(err)
	}
	return client{c}
}

func pair(t *testing.T, s *Server, addr string, token []byte) (id string, dk []byte) {
	cl := dial(t, addr)
	defer cl.c.Close()
	dev, _ := ecdh.P256().GenerateKey(rand.Reader)
	nc := dockcrypto.RandomBytes(16)
	cl.write(t, wire.Marshal(map[string]string{"type": "pair", "lang": "en", "devicePub": base64.StdEncoding.EncodeToString(dev.PublicKey().Bytes()),
		"nc": base64.StdEncoding.EncodeToString(nc), "name": "NCI Dock · Prueba", "model": "Prueba"}))
	ch := cl.json(t)
	if ch["type"] != "pair_challenge" {
		t.Fatalf("esperaba pair_challenge: %v", ch)
	}
	macPub, _ := base64.StdEncoding.DecodeString(ch["macPub"].(string))
	ns, _ := base64.StdEncoding.DecodeString(ch["ns"].(string))
	if dockcrypto.Fingerprint(macPub) != s.Reg.Fingerprint() {
		t.Fatal("huella")
	}
	shared, _ := dockcrypto.SharedSecret(dev, macPub)
	k := dockcrypto.PairingKey(shared, token, nc, ns)
	cm := dockcrypto.HMAC(k, []byte("client"), dev.PublicKey().Bytes(), macPub)
	cl.write(t, wire.Marshal(map[string]string{"type": "pair_confirm", "cm": base64.StdEncoding.EncodeToString(cm)}))
	ok := cl.json(t)
	if ok["type"] != "pair_ok" {
		t.Fatalf("esperaba pair_ok: %v", ok)
	}
	sm, _ := base64.StdEncoding.DecodeString(ok["sm"].(string))
	if !dockcrypto.ConstantTimeEqual(sm, dockcrypto.HMAC(k, []byte("server"), dev.PublicKey().Bytes(), macPub)) {
		t.Fatal("el equipo no demostró conocer el código")
	}
	return ok["deviceId"].(string), dockcrypto.DeviceKey(k)
}

func session(t *testing.T, addr, id string, dk []byte) (client, *dockcrypto.Sealer, *dockcrypto.Opener) {
	cl := dial(t, addr)
	nc := dockcrypto.RandomBytes(16)
	cl.write(t, wire.Marshal(map[string]string{"type": "hello", "lang": "es", "deviceId": id, "nc": base64.StdEncoding.EncodeToString(nc)}))
	ch := cl.json(t)
	if ch["type"] != "hello_challenge" {
		t.Fatalf("esperaba hello_challenge: %v", ch)
	}
	ns, _ := base64.StdEncoding.DecodeString(ch["ns"].(string))
	c2s, s2c := dockcrypto.SessionKeys(dk, nc, ns)
	return cl, dockcrypto.NewSealer(c2s), dockcrypto.NewOpener(s2c)
}

func TestPairThenSessionAndSnapshot(t *testing.T) {
	s, addr := start(t)
	defer s.Close()
	o := s.Reg.NewOffer(300)
	id, dk := pair(t, s, addr, o.Token)
	if s.Reg.Current() == nil || s.Reg.Current().ID != id {
		t.Fatal("el teléfono debe quedar registrado")
	}
	cl, seal, open := session(t, addr, id, dk)
	defer cl.c.Close()
	cl.write(t, seal.Seal([]byte(`{"type":"snapshot","appVersion":"0.7.6","lang":"es"}`)))
	pt, err := open.Open(cl.read(t))
	if err != nil {
		t.Fatal(err)
	}
	var m struct {
		Type     string
		Snapshot struct {
			MacName                                string
			Agents, Requests, Timers, Integrations []any
		}
	}
	if err := json.Unmarshal(pt, &m); err != nil || m.Type != "snapshot" || m.Snapshot.MacName != "PC de prueba" {
		t.Fatalf("instantánea: %s", pt)
	}
	// Las listas obligatorias deben salir como [] y no como null: el teléfono no admite null.
	if string(pt) == "" || !contains(pt, `"agents":[]`) || !contains(pt, `"requests":[]`) || !contains(pt, `"timers":[]`) || !contains(pt, `"integrations":[]`) {
		t.Fatalf("listas vacías: %s", pt)
	}
	if got := s.ConnectedDevices(); len(got) != 1 {
		t.Fatalf("conectados: %v", got)
	}
}

func contains(b []byte, s string) bool { return len(b) >= len(s) && indexOf(string(b), s) >= 0 }
func indexOf(h, n string) int {
	for i := 0; i+len(n) <= len(h); i++ {
		if h[i:i+len(n)] == n {
			return i
		}
	}
	return -1
}

func TestWrongCodeAndNoOfferAreRejected(t *testing.T) {
	s, addr := start(t)
	defer s.Close()
	cl := dial(t, addr)
	dev, _ := ecdh.P256().GenerateKey(rand.Reader)
	cl.write(t, wire.Marshal(map[string]string{"type": "pair", "devicePub": base64.StdEncoding.EncodeToString(dev.PublicKey().Bytes()), "nc": base64.StdEncoding.EncodeToString(dockcrypto.RandomBytes(16))}))
	if m := cl.json(t); m["code"] != "no_offer" {
		t.Fatalf("sin código vigente: %v", m)
	}
	s.Reg.NewOffer(300)
	cl2 := dial(t, addr)
	nc := dockcrypto.RandomBytes(16)
	cl2.write(t, wire.Marshal(map[string]string{"type": "pair", "devicePub": base64.StdEncoding.EncodeToString(dev.PublicKey().Bytes()), "nc": base64.StdEncoding.EncodeToString(nc)}))
	ch := cl2.json(t)
	macPub, _ := base64.StdEncoding.DecodeString(ch["macPub"].(string))
	ns, _ := base64.StdEncoding.DecodeString(ch["ns"].(string))
	shared, _ := dockcrypto.SharedSecret(dev, macPub)
	k := dockcrypto.PairingKey(shared, make([]byte, 10), nc, ns) // código equivocado
	cl2.write(t, wire.Marshal(map[string]string{"type": "pair_confirm", "cm": base64.StdEncoding.EncodeToString(dockcrypto.HMAC(k, []byte("client"), dev.PublicKey().Bytes(), macPub))}))
	if m := cl2.json(t); m["code"] != "bad_code" {
		t.Fatalf("código erróneo: %v", m)
	}
	if s.Reg.Current() != nil {
		t.Fatal("no debe emparejar con un código erróneo")
	}
}

func TestUnknownDeviceExpiredTrustAndTamper(t *testing.T) {
	s, addr := start(t)
	defer s.Close()
	cl := dial(t, addr)
	cl.write(t, wire.Marshal(map[string]string{"type": "hello", "deviceId": "no-existe", "nc": base64.StdEncoding.EncodeToString(dockcrypto.RandomBytes(16))}))
	if m := cl.json(t); m["code"] != "revoked" {
		t.Fatalf("dispositivo desconocido: %v", m)
	}
	o := s.Reg.NewOffer(300)
	id, dk := pair(t, s, addr, o.Token)
	// una trama manipulada cierra la conexión
	c2, seal, _ := session(t, addr, id, dk)
	f := seal.Seal([]byte(`{"type":"ping"}`))
	f[len(f)-1] ^= 1
	c2.write(t, f)
	c2.c.SetReadDeadline(time.Now().Add(2 * time.Second))
	if _, err := io.ReadFull(c2.c, make([]byte, 4)); err == nil {
		t.Fatal("una trama manipulada debe cerrar la conexión")
	}
	// permiso vencido: no recibe datos y se le avisa
	_ = s.Reg.LockNow(id)
	c3, seal3, open3 := session(t, addr, id, dk)
	defer c3.c.Close()
	c3.write(t, seal3.Seal([]byte(`{"type":"snapshot"}`)))
	pt, err := open3.Open(c3.read(t))
	if err != nil || !contains(pt, `"expired"`) {
		t.Fatalf("permiso vencido: %s %v", pt, err)
	}
}
