// Package i18n traduce los textos del programa de Windows con los mismos archivos que el Mac y el teléfono
// (i18n/lang/<código>.json). El texto en español es la clave; los datos van como {0}, {1}…
// Si falta una traducción se muestra en español. Sin catálogo del idioma pedido se usa inglés.
package i18n

import (
	"embed"
	"encoding/json"
	"io/fs"
	"strings"
)

//go:embed lang/*.json
var embedded embed.FS

type Catalog struct{ langs map[string]map[string]string }

// Embedded carga los idiomas incluidos en el programa.
func Embedded() *Catalog {
	sub, _ := fs.Sub(embedded, "lang")
	c, _ := Load(sub)
	return c
}

func Load(fsys fs.FS) (*Catalog, error) {
	c := &Catalog{langs: map[string]map[string]string{}}
	entries, err := fs.ReadDir(fsys, ".")
	if err != nil {
		return c, err
	}
	for _, e := range entries {
		if e.IsDir() || !strings.HasSuffix(e.Name(), ".json") {
			continue
		}
		b, err := fs.ReadFile(fsys, e.Name())
		if err != nil {
			continue
		}
		var m map[string]string
		if json.Unmarshal(b, &m) == nil { // un archivo mal escrito no impide abrir el programa
			c.langs[strings.TrimSuffix(e.Name(), ".json")] = m
		}
	}
	return c, nil
}

// Mark señala un texto que se traducirá más tarde con T (listas fijas o textos que viajan por otro camino).
func Mark(s string) string { return s }

func Format(t string, args []any) string {
	if len(args) == 0 {
		return t
	}
	pairs := make([]string, 0, len(args)*2)
	for i, a := range args {
		pairs = append(pairs, "{"+string(rune('0'+i))+"}", toString(a))
	}
	return strings.NewReplacer(pairs...).Replace(t)
}

func toString(a any) string {
	switch v := a.(type) {
	case string:
		return v
	case interface{ String() string }:
		return v.String()
	}
	b, _ := json.Marshal(a)
	return strings.Trim(string(b), `"`)
}

// Code normaliza un código de idioma («es-US» → «es»).
func Code(lang string) string {
	l := strings.ToLower(strings.TrimSpace(lang))
	if i := strings.IndexAny(l, "-_"); i > 0 {
		l = l[:i]
	}
	return l
}

func (c *Catalog) Has(lang string) bool { _, ok := c.langs[Code(lang)]; return ok }

func (c *Catalog) Choices() []string {
	var out []string
	for k := range c.langs {
		out = append(out, k)
	}
	return out
}

// T devuelve el texto en el idioma pedido.
func (c *Catalog) T(lang, key string, args ...any) string {
	l := Code(lang)
	if l == "es" || c == nil {
		return Format(key, args)
	}
	chain := []string{l, "en"}
	for _, code := range chain {
		if t, ok := c.langs[code][key]; ok && t != "" {
			return Format(t, args)
		}
	}
	return Format(key, args)
}
