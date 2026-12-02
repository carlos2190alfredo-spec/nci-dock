package i18n

import (
	"os"
	"path/filepath"
	"testing"
	"testing/fstest"
)

func TestTranslationRules(t *testing.T) {
	c, _ := Load(fstest.MapFS{"en.json": {Data: []byte(`{"_name":"English","Hola {0}":"Hi {0}"}`)}, "roto.json": {Data: []byte(`{no`)}})
	if c.T("es-US", "Hola {0}", "Ana") != "Hola Ana" || c.T("en", "Hola {0}", "Ana") != "Hi Ana" {
		t.Fatal("es y en")
	}
	if c.T("fr", "Hola {0}", "Ana") != "Hi Ana" || c.T("zz", "Sin traducción") != "Sin traducción" {
		t.Fatal("sin catálogo: inglés; sin texto: español")
	}
	if Format("{1} de {0}", []any{"Ana", 5}) != "5 de Ana" || Format("{0} y {1}", []any{"{1}", "b"}) != "{1} y b" {
		t.Fatal("datos")
	}
}

// Los catálogos incluidos deben ser idénticos a i18n/lang del repositorio (scripts/build-windows.sh los copia).
func TestEmbeddedCatalogsMatchTheSharedOnes(t *testing.T) {
	shared, err := filepath.Glob("../../../i18n/lang/*.json")
	if err != nil || len(shared) == 0 {
		t.Skip("sin i18n/lang compartido")
	}
	for _, f := range shared {
		want, _ := os.ReadFile(f)
		got, err := os.ReadFile(filepath.Join("lang", filepath.Base(f)))
		if err != nil || string(got) != string(want) {
			t.Fatalf("%s no coincide: ejecuta scripts/build-windows.sh", filepath.Base(f))
		}
	}
	if !Embedded().Has("en") {
		t.Fatal("el inglés debe estar incluido")
	}
}
