// Package dockcrypto implementa el protocolo criptográfico de NCI Dock (v1). Debe coincidir byte a byte con
// mac/Sources/DockCore/Crypto.swift y android/.../net/DockCrypto.kt (ver las pruebas con vectores fijos).
//
//	K  = HKDF-SHA256(ikm: ECDH-P256(device, mac), salt: T, info: "ncidock-pair-v1" || nc || ns, 32)
//	cm = HMAC-SHA256(K, "client" || devicePub || macPub)      sm = HMAC-SHA256(K, "server" || devicePub || macPub)
//	DK = HKDF-SHA256(ikm: K, salt: empty, info: "ncidock-device-key-v1", 32)
//	c2s / s2c = HKDF(DK, salt: nc || ns, info: "ncidock-c2s-v1" / "ncidock-s2c-v1")
//	Trama = contador (8 bytes BE) || AES-256-GCM(ciphertext || tag), nonce = 0x00000000 || contador.
package dockcrypto

import (
	"crypto/aes"
	"crypto/cipher"
	"crypto/ecdh"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/binary"
	"encoding/hex"
	"errors"
	"strings"
)

func RandomBytes(n int) []byte {
	b := make([]byte, n)
	if _, err := rand.Read(b); err != nil {
		panic("sin fuente de aleatoriedad: " + err.Error()) // nunca se continúa con claves predecibles
	}
	return b
}

// HKDF es HKDF-SHA256 (RFC 5869). Una sal vacía equivale a una cadena de ceros del tamaño del hash.
func HKDF(ikm, salt, info []byte, length int) []byte {
	if len(salt) == 0 {
		salt = make([]byte, sha256.Size)
	}
	ext := hmac.New(sha256.New, salt)
	ext.Write(ikm)
	prk := ext.Sum(nil)
	var out, prev []byte
	for i := byte(1); len(out) < length; i++ {
		m := hmac.New(sha256.New, prk)
		m.Write(prev)
		m.Write(info)
		m.Write([]byte{i})
		prev = m.Sum(nil)
		out = append(out, prev...)
	}
	return out[:length]
}

func HMAC(key []byte, parts ...[]byte) []byte {
	m := hmac.New(sha256.New, key)
	for _, p := range parts {
		m.Write(p)
	}
	return m.Sum(nil)
}

func SHA256(b []byte) []byte { h := sha256.Sum256(b); return h[:] }

// Fingerprint: primeros 8 bytes del SHA-256 de la clave pública (x963), en hexadecimal.
func Fingerprint(pub []byte) string { return hex.EncodeToString(SHA256(pub)[:8]) }

func ConstantTimeEqual(a, b []byte) bool { return subtle.ConstantTimeCompare(a, b) == 1 }

func NewIdentity() (*ecdh.PrivateKey, error) { return ecdh.P256().GenerateKey(rand.Reader) }

// SharedSecret hace ECDH con la clave pública del teléfono (formato x963, 65 bytes).
func SharedSecret(priv *ecdh.PrivateKey, peerX963 []byte) ([]byte, error) {
	pub, err := ecdh.P256().NewPublicKey(peerX963)
	if err != nil {
		return nil, err
	}
	return priv.ECDH(pub)
}

func PairingKey(shared, token, nc, ns []byte) []byte {
	info := append(append([]byte("ncidock-pair-v1"), nc...), ns...)
	return HKDF(shared, token, info, 32)
}

func DeviceKey(pairingKey []byte) []byte {
	return HKDF(pairingKey, nil, []byte("ncidock-device-key-v1"), 32)
}

func SessionKeys(deviceKey, nc, ns []byte) (c2s, s2c []byte) {
	salt := append(append([]byte{}, nc...), ns...)
	return HKDF(deviceKey, salt, []byte("ncidock-c2s-v1"), 32), HKDF(deviceKey, salt, []byte("ncidock-s2c-v1"), 32)
}

var (
	ErrReplay   = errors.New("trama repetida")
	ErrTooShort = errors.New("trama demasiado corta")
	ErrDecrypt  = errors.New("no se pudo descifrar")
)

func gcm(key []byte) cipher.AEAD {
	b, err := aes.NewCipher(key)
	if err != nil {
		panic(err)
	}
	g, err := cipher.NewGCM(b)
	if err != nil {
		panic(err)
	}
	return g
}

// Sealer cifra tramas en un sentido con un contador creciente.
type Sealer struct {
	aead    cipher.AEAD
	counter uint64
}

func NewSealer(key []byte) *Sealer { return &Sealer{aead: gcm(key)} }

func (s *Sealer) Seal(plaintext []byte) []byte {
	s.counter++
	var ctr [8]byte
	binary.BigEndian.PutUint64(ctr[:], s.counter)
	nonce := append(make([]byte, 4), ctr[:]...)
	return append(ctr[:], s.aead.Seal(nil, nonce, plaintext, nil)...)
}

// Opener descifra y rechaza tramas repetidas o atrasadas.
type Opener struct {
	aead cipher.AEAD
	last uint64
}

func NewOpener(key []byte) *Opener { return &Opener{aead: gcm(key)} }

func (o *Opener) Open(frame []byte) ([]byte, error) {
	if len(frame) < 8+16 {
		return nil, ErrTooShort
	}
	ctr := binary.BigEndian.Uint64(frame[:8])
	if ctr <= o.last {
		return nil, ErrReplay
	}
	nonce := append(make([]byte, 4), frame[:8]...)
	pt, err := o.aead.Open(nil, nonce, frame[8:], nil)
	if err != nil {
		return nil, ErrDecrypt
	}
	o.last = ctr
	return pt, nil
}

const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"

// Base32Encode: RFC 4648 sin relleno.
func Base32Encode(data []byte) string {
	var out strings.Builder
	buffer, bits := 0, 0
	for _, b := range data {
		buffer = buffer<<8 | int(b)
		bits += 8
		for bits >= 5 {
			out.WriteByte(alphabet[(buffer>>(bits-5))&31])
			bits -= 5
		}
		buffer &= (1 << bits) - 1
	}
	if bits > 0 {
		out.WriteByte(alphabet[(buffer<<(5-bits))&31])
	}
	return out.String()
}

// Base32Decode tolera minúsculas, espacios, guiones y confunde 0→O y 1→I como el resto de las apps.
func Base32Decode(s string) ([]byte, bool) {
	var out []byte
	buffer, bits := 0, 0
	for _, c := range strings.ToUpper(s) {
		switch c {
		case ' ', '\t', '\n', '\r', '-':
			continue
		case '0':
			c = 'O'
		case '1':
			c = 'I'
		}
		v := strings.IndexRune(alphabet, c)
		if v < 0 {
			return nil, false
		}
		buffer = buffer<<5 | v
		bits += 5
		if bits >= 8 {
			out = append(out, byte((buffer>>(bits-8))&0xff))
			bits -= 8
			buffer &= (1 << bits) - 1
		}
	}
	return out, true
}

// Base32Grouped muestra el código en grupos de 4 separados por guiones.
func Base32Grouped(s string) string {
	var parts []string
	for i := 0; i < len(s); i += 4 {
		j := i + 4
		if j > len(s) {
			j = len(s)
		}
		parts = append(parts, s[i:j])
	}
	return strings.Join(parts, "-")
}
