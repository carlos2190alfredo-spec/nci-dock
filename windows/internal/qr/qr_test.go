package qr

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

// Textos de distinta longitud para cubrir varias versiones (1 a 10).
func samples() map[string]string {
	pair := "ncidock://pair?v=1&h=192.168.100.200&p=47420&t=ABCDEFGHIJKLMNOP&f=0123456789abcdef&n=Equipo%20de%20Ana"
	return map[string]string{
		"v1": "HOLA", "v2": strings.Repeat("a", 30), "v3": strings.Repeat("b", 50), "v4": strings.Repeat("c", 60),
		"v5": strings.Repeat("d", 100), "v6": strings.Repeat("e", 120), "v7": strings.Repeat("f", 150),
		"v8": strings.Repeat("g", 180), "v9": strings.Repeat("h", 200), "v10": strings.Repeat("i", 210),
		"pair": pair, "url": "https://github.com/ejemplo/ncidock/releases/latest/download/NCI-Dock-android.apk",
	}
}

func TestVersionsAndLimits(t *testing.T) {
	m, err := Encode("HOLA")
	if err != nil || len(m) != 21 {
		t.Fatalf("v1 debe ser 21×21, es %d (%v)", len(m), err)
	}
	if _, err := Encode(strings.Repeat("x", 400)); err == nil {
		t.Fatal("un texto demasiado largo debe rechazarse")
	}
	m, _ = Encode(samples()["pair"])
	if len(m) < 41 || len(m) > 57 {
		t.Fatalf("el enlace de emparejamiento cabe en una versión 5–8: %d", len(m))
	}
}

func TestFormatInfoMatchesTheSpecification(t *testing.T) {
	// Ejemplos de la norma ISO 18004: nivel M, máscara 5 → 100000011001110.
	if got := bchFormat(0<<3 | 5); got != 0b100000011001110 {
		t.Fatalf("formato M/5: %015b", got)
	}
	// Información de versión 7 = 000111110010010100.
	if got := bchVersion(7); got != 0b000111110010010100 {
		t.Fatalf("versión 7: %018b", got)
	}
}

// Con NCIDOCK_QR_DIR escribe PNG para descodificarlos con un lector externo (ver scripts/qr-decode.swift).
func TestWritePNGsForExternalDecoder(t *testing.T) {
	dir := os.Getenv("NCIDOCK_QR_DIR")
	if dir == "" {
		t.Skip("sin NCIDOCK_QR_DIR")
	}
	for name, text := range samples() {
		m, err := Encode(text)
		if err != nil {
			t.Fatal(name, err)
		}
		if err := os.WriteFile(filepath.Join(dir, name+".png"), PNG(m, 6), 0o644); err != nil {
			t.Fatal(err)
		}
		if err := os.WriteFile(filepath.Join(dir, name+".txt"), []byte(text), 0o644); err != nil {
			t.Fatal(err)
		}
	}
}
