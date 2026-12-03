// Package registry guarda la identidad de este equipo, el teléfono emparejado y el código de emparejamiento
// vigente. En Windows el archivo se protege con DPAPI (solo lo abre este usuario de Windows en este equipo).
package registry

import (
	"crypto/ecdh"
	"crypto/rand"
	"encoding/json"
	"errors"
	"os"
	"path/filepath"
	"sync"
	"time"

	"ncidock/internal/dockcrypto"
)

// Permiso temporal del teléfono: 5 días, renovable solo por la persona que está delante del equipo.
const TrustDuration = 5 * 86400.0
const clockSlack = 600.0

type Device struct {
	ID           string   `json:"id"`
	Name         string   `json:"name"`
	Model        string   `json:"model"`
	Key          []byte   `json:"key"` // DK, 32 bytes
	PairedAt     float64  `json:"pairedAt"`
	LastSeen     *float64 `json:"lastSeen,omitempty"`
	AuthorizedAt *float64 `json:"authorizedAt,omitempty"`
	TrustedUntil *float64 `json:"trustedUntil,omitempty"`
}

// TrustValid replica mac/.../Trust.swift: vencido, sin conceder o con el reloj atrasado = no válido.
func TrustValid(authorizedAt, until *float64, now float64) bool {
	if authorizedAt == nil || until == nil {
		return false
	}
	return now < *until && now >= *authorizedAt-clockSlack && *until-*authorizedAt <= TrustDuration+1
}

func (d Device) Trusted(now float64) bool { return TrustValid(d.AuthorizedAt, d.TrustedUntil, now) }

type Offer struct {
	Token     []byte
	ExpiresAt float64
	Attempts  int
}

type file struct {
	Identity []byte   `json:"identity"`
	Devices  []Device `json:"devices"`
}

type Registry struct {
	mu       sync.Mutex
	path     string
	identity *ecdh.PrivateKey
	devices  map[string]Device
	offer    *Offer
	Now      func() float64
	// OnRevoke se llama (sin el cerrojo) al sustituir o revocar un dispositivo para cortar su conexión.
	OnRevoke func(id string)
}

func Now() float64 { return float64(time.Now().UnixNano()) / 1e9 }

// Open lee el archivo protegido o crea una identidad nueva. protect/unprotect cifran el contenido (DPAPI en Windows).
func Open(path string) (*Registry, error) {
	r := &Registry{path: path, devices: map[string]Device{}, Now: Now}
	raw, err := os.ReadFile(path)
	switch {
	case err == nil:
		plain, perr := unprotect(raw)
		if perr != nil {
			return nil, errors.New("no se pudo abrir el registro de dispositivos: " + perr.Error())
		}
		var f file
		if json.Unmarshal(plain, &f) != nil {
			return nil, errors.New("el registro de dispositivos está dañado")
		}
		if k, kerr := ecdh.P256().NewPrivateKey(f.Identity); kerr == nil {
			r.identity = k
		}
		for _, d := range f.Devices {
			r.devices[d.ID] = d
		}
	case !os.IsNotExist(err):
		return nil, err
	}
	if r.identity == nil {
		k, kerr := ecdh.P256().GenerateKey(rand.Reader)
		if kerr != nil {
			return nil, kerr
		}
		r.identity = k
		if err := r.persistLocked(); err != nil {
			return nil, err
		}
	}
	return r, nil
}

func (r *Registry) persistLocked() error {
	f := file{Identity: r.identity.Bytes()}
	for _, d := range r.devices {
		f.Devices = append(f.Devices, d)
	}
	plain, _ := json.Marshal(f)
	blob, err := protect(plain)
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(r.path), 0o700); err != nil {
		return err
	}
	tmp := r.path + ".tmp"
	if err := os.WriteFile(tmp, blob, 0o600); err != nil {
		return err
	}
	return os.Rename(tmp, r.path)
}

func (r *Registry) PublicKey() []byte          { return r.identity.PublicKey().Bytes() }
func (r *Registry) Fingerprint() string        { return dockcrypto.Fingerprint(r.PublicKey()) }
func (r *Registry) Identity() *ecdh.PrivateKey { return r.identity }

func (r *Registry) Device(id string) (Device, bool) {
	r.mu.Lock()
	defer r.mu.Unlock()
	d, ok := r.devices[id]
	return d, ok
}

// Current es el único teléfono emparejado.
func (r *Registry) Current() *Device {
	r.mu.Lock()
	defer r.mu.Unlock()
	for _, d := range r.devices {
		d := d
		return &d
	}
	return nil
}

func (r *Registry) NewOffer(validFor float64) Offer {
	r.mu.Lock()
	defer r.mu.Unlock()
	o := Offer{Token: dockcrypto.RandomBytes(10), ExpiresAt: r.Now() + validFor}
	r.offer = &o
	return o
}

func (r *Registry) CancelOffer() { r.mu.Lock(); r.offer = nil; r.mu.Unlock() }

// MaxFailedAttempts son las pruebas de código fallidas que admite un código antes de anularse.
const MaxFailedAttempts = 5

// CurrentToken devuelve el código vigente. Abrir una conexión no gasta intentos: si no, cualquier equipo de la red
// los agotaría sin conocer el código.
func (r *Registry) CurrentToken() []byte {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.offer == nil || r.offer.ExpiresAt <= r.Now() || r.offer.Attempts >= MaxFailedAttempts {
		r.offer = nil
		return nil
	}
	return r.offer.Token
}

// RecordFailedAttempt cuenta una prueba de código fallida; al llegar al máximo el código se anula.
func (r *Registry) RecordFailedAttempt() {
	r.mu.Lock()
	defer r.mu.Unlock()
	if r.offer == nil {
		return
	}
	r.offer.Attempts++
	if r.offer.Attempts >= MaxFailedAttempts {
		r.offer = nil
	}
}

// Add empareja un teléfono nuevo: sustituye al anterior y consume el código.
func (r *Registry) Add(d Device) error {
	r.mu.Lock()
	t := r.Now()
	d.AuthorizedAt = &t
	u := t + TrustDuration
	d.TrustedUntil = &u
	var old []string
	for id := range r.devices {
		if id != d.ID {
			old = append(old, id)
		}
	}
	r.devices = map[string]Device{d.ID: d}
	r.offer = nil
	err := r.persistLocked()
	cb := r.OnRevoke
	r.mu.Unlock()
	if cb != nil {
		for _, id := range old {
			cb(id)
		}
	}
	return err
}

func (r *Registry) Revoke(id string) error {
	r.mu.Lock()
	delete(r.devices, id)
	err := r.persistLocked()
	cb := r.OnRevoke
	r.mu.Unlock()
	if cb != nil {
		cb(id)
	}
	return err
}

// Authorize renueva 5 días. Quien lo llama ya comprobó que la persona está delante del equipo.
func (r *Registry) Authorize(id string) error {
	r.mu.Lock()
	defer r.mu.Unlock()
	d, ok := r.devices[id]
	if !ok {
		return errors.New("dispositivo desconocido")
	}
	t := r.Now()
	u := t + TrustDuration
	d.AuthorizedAt, d.TrustedUntil = &t, &u
	r.devices[id] = d
	return r.persistLocked()
}

// LockNow solo reduce permisos.
func (r *Registry) LockNow(id string) error {
	r.mu.Lock()
	defer r.mu.Unlock()
	d, ok := r.devices[id]
	if !ok {
		return nil
	}
	t := r.Now()
	d.TrustedUntil = &t
	r.devices[id] = d
	return r.persistLocked()
}

func (r *Registry) Touch(id string) {
	r.mu.Lock()
	defer r.mu.Unlock()
	if d, ok := r.devices[id]; ok {
		t := r.Now()
		if d.LastSeen == nil || t-*d.LastSeen > 3600 { // como mucho una vez por hora
			d.LastSeen = &t
			r.devices[id] = d
			_ = r.persistLocked()
		}
	}
}
