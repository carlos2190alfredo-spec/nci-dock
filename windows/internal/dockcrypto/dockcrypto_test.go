package dockcrypto

import (
	"bytes"
	"crypto/ecdh"
	"crypto/rand"
	"encoding/base64"
	"encoding/hex"
	"testing"
)

func TestHKDFRFC5869Case1(t *testing.T) {
	ikm := bytes.Repeat([]byte{0x0b}, 22)
	salt := make([]byte, 13)
	for i := range salt {
		salt[i] = byte(i)
	}
	info := make([]byte, 10)
	for i := range info {
		info[i] = byte(0xf0 + i)
	}
	got := hex.EncodeToString(HKDF(ikm, salt, info, 42))
	want := "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865"
	if got != want {
		t.Fatalf("HKDF: %s", got)
	}
}

// Vectores impresos por mac/.../dockcore-selftest (VECTOR c2s / VECTOR frame1): el Mac y Windows deben coincidir.
func TestSessionVectorsMatchTheMac(t *testing.T) {
	k, _ := SessionKeys(bytes.Repeat([]byte{7}, 32), bytes.Repeat([]byte{1}, 16), bytes.Repeat([]byte{2}, 16))
	if got := hex.EncodeToString(k); got != "92e17d097803acef9d74bfebd73647f77395badd495279db4802aa971569bfcf" {
		t.Fatalf("c2s: %s", got)
	}
	if got := base64.StdEncoding.EncodeToString(NewSealer(k).Seal([]byte("ping"))); got != "AAAAAAAAAAEZHykE9vP2R7AibbVdwWR7VRCLuw==" {
		t.Fatalf("frame1: %s", got)
	}
}

func TestPairingAgreesAndRejectsWrongToken(t *testing.T) {
	mac, _ := NewIdentity()
	dev, _ := ecdh.P256().GenerateKey(rand.Reader)
	token, nc, ns := RandomBytes(10), RandomBytes(16), RandomBytes(16)
	s1, err := SharedSecret(mac, dev.PublicKey().Bytes())
	s2, err2 := SharedSecret(dev, mac.PublicKey().Bytes())
	if err != nil || err2 != nil || !bytes.Equal(s1, s2) {
		t.Fatal("ECDH no coincide")
	}
	k1 := PairingKey(s1, token, nc, ns)
	bad := PairingKey(s2, bytes.Repeat([]byte{0}, 10), nc, ns)
	cm := HMAC(k1, []byte("client"), dev.PublicKey().Bytes(), mac.PublicKey().Bytes())
	cmBad := HMAC(bad, []byte("client"), dev.PublicKey().Bytes(), mac.PublicKey().Bytes())
	if ConstantTimeEqual(cm, cmBad) {
		t.Fatal("un código erróneo no debe dar la misma confirmación")
	}
	if len(Fingerprint(mac.PublicKey().Bytes())) != 16 {
		t.Fatal("huella")
	}
}

func TestFramesRejectReplayTamperAndWrongDirection(t *testing.T) {
	c2s, s2c := SessionKeys(RandomBytes(32), RandomBytes(16), RandomBytes(16))
	s, o := NewSealer(c2s), NewOpener(c2s)
	f1, f2 := s.Seal([]byte("hola")), s.Seal([]byte("dos"))
	if pt, err := o.Open(f1); err != nil || string(pt) != "hola" {
		t.Fatal("trama 1")
	}
	if _, err := o.Open(f1); err != ErrReplay {
		t.Fatal("la repetición debe rechazarse")
	}
	tampered := append([]byte{}, f2...)
	tampered[len(tampered)-1] ^= 0xff
	if _, err := o.Open(tampered); err != ErrDecrypt {
		t.Fatal("la manipulación debe rechazarse")
	}
	if pt, err := o.Open(f2); err != nil || string(pt) != "dos" {
		t.Fatal("trama 2 tras manipulación rechazada")
	}
	if _, err := NewOpener(s2c).Open(f2); err == nil {
		t.Fatal("las claves de cada sentido son distintas")
	}
	if _, err := o.Open([]byte{1, 2, 3}); err != ErrTooShort {
		t.Fatal("trama corta")
	}
}

func TestBase32(t *testing.T) {
	tok := []byte{0x01, 0x23, 0x45, 0x67, 0x89, 0xab, 0xcd, 0xef, 0x10, 0x32}
	enc := Base32Encode(tok)
	if len(enc) != 16 {
		t.Fatal("longitud")
	}
	if dec, ok := Base32Decode(Base32Grouped(enc) + " "); !ok || !bytes.Equal(dec, tok) {
		t.Fatal("ida y vuelta con grupos")
	}
	if dec, _ := Base32Decode("abcd-efgh-ijkl-mnop"); len(dec) != 10 {
		t.Fatal("minúsculas")
	}
	if _, ok := Base32Decode("8888"); ok {
		t.Fatal("el 8 no existe en el alfabeto")
	}
}
