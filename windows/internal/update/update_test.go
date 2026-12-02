package update

import (
	"strings"
	"testing"
)

const man = "https://github.com/acme/dock/releases/latest/download/update.json"

func js(version, u, sha string) []byte {
	return []byte(`{"schema":1,"version":"` + version + `","notes":{"es":"Novedades","en":"News"},"windows":{"url":"` + u + `","sha256":"` + sha + `"}}`)
}

func TestVersionOrder(t *testing.T) {
	if !IsNewer("0.7.10", "0.7.9") || !IsNewer("0.8.0", "0.7.4-beta") || IsNewer("0.7.4", "0.7.4") || IsNewer("0.7.3", "0.7.4") {
		t.Fatal("orden de versiones")
	}
}

func TestParseAndProvenance(t *testing.T) {
	sha := strings.Repeat("a", 64)
	ok := "https://github.com/acme/dock/releases/download/v0.8.0/NCIDock-windows.zip"
	if i := Parse(js("0.8.0", ok, sha), man, "en", false); i == nil || i.Notes != "News" || i.Version != "0.8.0" {
		t.Fatalf("válido: %+v", i)
	}
	for name, d := range map[string][]byte{
		"otra publicación": js("0.8.0", "https://github.com/evil/dock/releases/download/v1/x.zip", sha),
		"http":             js("0.8.0", "http://github.com/acme/dock/releases/download/v1/x.zip", sha),
		"huella corta":     js("0.8.0", ok, "abc"),
		"versión rara":     js("latest", ok, sha),
		"no es json":       []byte("<html>"),
	} {
		if Parse(d, man, "es", false) != nil {
			t.Fatal("debe rechazarse:", name)
		}
	}
	if AllowedDownload(man, "https://github.com/acme/dock/releases/download/../../x", false) {
		t.Fatal("..")
	}
	if !AllowedDownload("http://127.0.0.1:8765/update.json", "http://127.0.0.1:8765/a.zip", true) || AllowedDownload("http://127.0.0.1:8765/update.json", "http://127.0.0.1:8765/a.zip", false) {
		t.Fatal("servidor local solo con la opción de pruebas")
	}
}
