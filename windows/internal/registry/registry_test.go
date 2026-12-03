package registry

import (
	"path/filepath"
	"testing"
)

func TestTrustPolicyMatchesTheMac(t *testing.T) {
	a, u := 1000.0, 1000.0+TrustDuration
	if !TrustValid(&a, &u, 1000+3600) {
		t.Fatal("vigente")
	}
	if TrustValid(&a, &u, u+1) {
		t.Fatal("vencido")
	}
	if TrustValid(&a, &u, a-clockSlack-1) {
		t.Fatal("reloj atrasado")
	}
	long := a + TrustDuration + 100
	if TrustValid(&a, &long, a+1) {
		t.Fatal("no se puede alargar el permiso")
	}
	if TrustValid(nil, &u, 1) || TrustValid(&a, nil, 1) {
		t.Fatal("sin conceder")
	}
}

func TestPairingOfferAttemptsAndExpiry(t *testing.T) {
	r, err := Open(filepath.Join(t.TempDir(), "r.bin"))
	if err != nil {
		t.Fatal(err)
	}
	now := 5000.0
	r.Now = func() float64 { return now }
	if r.CurrentToken() != nil {
		t.Fatal("sin código")
	}
	r.NewOffer(300)
	for i := 0; i < 50; i++ { // abrir conexiones no gasta intentos
		if r.CurrentToken() == nil {
			t.Fatalf("consulta %d: abrir conexiones no debe anular el código", i)
		}
	}
	for i := 0; i < MaxFailedAttempts; i++ {
		if r.CurrentToken() == nil {
			t.Fatalf("intento %d", i)
		}
		r.RecordFailedAttempt()
	}
	if r.CurrentToken() != nil {
		t.Fatal("el código se anula tras los intentos fallidos")
	}
	r.NewOffer(300)
	now += 301
	if r.CurrentToken() != nil {
		t.Fatal("el código caduca a los 5 minutos")
	}
}

func TestPersistenceSingleDeviceAndRevoke(t *testing.T) {
	path := filepath.Join(t.TempDir(), "r.bin")
	r, _ := Open(path)
	fp := r.Fingerprint()
	var revoked []string
	r.OnRevoke = func(id string) { revoked = append(revoked, id) }
	_ = r.Add(Device{ID: "a", Name: "Uno", Key: []byte{1}})
	_ = r.Add(Device{ID: "b", Name: "Dos", Key: []byte{2}})
	if len(revoked) != 1 || revoked[0] != "a" || r.Current().ID != "b" {
		t.Fatalf("un solo teléfono: %v", revoked)
	}
	r2, err := Open(path)
	if err != nil || r2.Fingerprint() != fp {
		t.Fatal("la identidad debe conservarse")
	}
	d, ok := r2.Device("b")
	if !ok || !d.Trusted(Now()) {
		t.Fatal("el dispositivo debe conservarse con su permiso")
	}
	_ = r2.LockNow("b")
	if d, _ := r2.Device("b"); d.Trusted(Now() + 1) {
		t.Fatal("bloquear quita el permiso")
	}
	_ = r2.Authorize("b")
	if d, _ := r2.Device("b"); !d.Trusted(Now()) {
		t.Fatal("renovar")
	}
	_ = r2.Revoke("b")
	if r2.Current() != nil {
		t.Fatal("revocado")
	}
}
