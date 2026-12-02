// Package update busca versiones nuevas en el update.json de la publicación (el mismo que usan el Mac y el
// teléfono) y descarga el archivo comprobando su huella SHA-256. Nunca instala nada por su cuenta.
package update

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"errors"
	"io"
	"net/http"
	"net/url"
	"regexp"
	"runtime"
	"strconv"
	"strings"
	"time"
)

type entry struct {
	URL    string `json:"url"`
	SHA256 string `json:"sha256"`
}

// choose elige el archivo nativo en ARM64 si existe; en cualquier otro caso (o si falta), el de x64.
func choose(goarch string, x64, arm64 *entry) *entry {
	if goarch == "arm64" && arm64 != nil {
		return arm64
	}
	return x64
}

type Info struct {
	Version string
	Notes   string
	URL     string
	SHA256  string
}

var versionRe = regexp.MustCompile(`^\d+(\.\d+){1,3}$`)
var shaRe = regexp.MustCompile(`^[0-9a-f]{64}$`)

// Parse devuelve la entrada «windows»; nil si el archivo no tiene la forma esperada o apunta fuera de la publicación.
func Parse(data []byte, manifestURL, lang string, allowInsecure bool) *Info {
	var m struct {
		Schema  *int              `json:"schema"`
		Version string            `json:"version"`
		Notes   map[string]string `json:"notes"`
		Windows *entry            `json:"windows"`
		// Windows en ARM (Surface, portátiles Snapdragon): archivo nativo aparte; si falta, se usa el de x64 (Windows 11 lo emula).
		WindowsARM64 *entry `json:"windowsArm64"`
	}
	if json.Unmarshal(data, &m) != nil || (m.Schema != nil && *m.Schema != 1) || !versionRe.MatchString(m.Version) {
		return nil
	}
	pick := choose(runtime.GOARCH, m.Windows, m.WindowsARM64)
	if pick == nil {
		return nil
	}
	sha := strings.ToLower(pick.SHA256)
	if !shaRe.MatchString(sha) || !AllowedDownload(manifestURL, pick.URL, allowInsecure) {
		return nil
	}
	notes := m.Notes[lang]
	if notes == "" {
		notes = m.Notes["en"]
	}
	if notes == "" {
		notes = m.Notes["es"]
	}
	if r := []rune(notes); len(r) > 600 {
		notes = string(r[:600])
	}
	return &Info{Version: m.Version, Notes: notes, URL: pick.URL, SHA256: sha}
}

// IsNewer compara número a número; lo que sigue a «-» se ignora.
func IsNewer(candidate, current string) bool {
	parts := func(v string) []int {
		var out []int
		for _, p := range strings.Split(strings.SplitN(v, "-", 2)[0], ".") {
			n, _ := strconv.Atoi(p)
			out = append(out, n)
		}
		return out
	}
	a, b := parts(candidate), parts(current)
	for i := 0; i < max(len(a), len(b)); i++ {
		x, y := 0, 0
		if i < len(a) {
			x = a[i]
		}
		if i < len(b) {
			y = b[i]
		}
		if x != y {
			return x > y
		}
	}
	return false
}

// AllowedDownload: solo HTTPS (HTTP únicamente para pruebas locales) y dentro de la misma publicación.
func AllowedDownload(manifestURL, u string, allowInsecure bool) bool {
	if !strings.HasPrefix(u, "https://") && !(allowInsecure && strings.HasPrefix(u, "http://")) {
		return false
	}
	var base string
	if i := strings.Index(manifestURL, "/releases/"); i >= 0 {
		base = manifestURL[:i] + "/releases/"
	} else if j := strings.LastIndex(manifestURL, "/"); j >= 0 {
		base = manifestURL[:j+1]
	}
	return strings.HasPrefix(u, base) && !strings.Contains(u, "..")
}

func IsLoopback(u string) bool {
	p, err := url.Parse(u)
	return err == nil && (p.Hostname() == "127.0.0.1" || p.Hostname() == "localhost" || p.Hostname() == "::1")
}

var client = &http.Client{Timeout: 20 * time.Second}

func get(u string, max int64, version string) ([]byte, error) {
	req, _ := http.NewRequest("GET", u, nil)
	req.Header.Set("User-Agent", "NCIDock-Windows/"+version)
	resp, err := client.Do(req)
	if err != nil {
		return nil, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != 200 {
		return nil, errors.New("http " + strconv.Itoa(resp.StatusCode))
	}
	if resp.Request.URL.Scheme != "https" && !IsLoopback(resp.Request.URL.String()) {
		return nil, errors.New("redirección a una dirección no segura")
	}
	b, err := io.ReadAll(io.LimitReader(resp.Body, max+1))
	if err == nil && int64(len(b)) > max {
		err = errors.New("archivo demasiado grande")
	}
	return b, err
}

// Check devuelve la versión nueva, o nil si no hay.
func Check(manifestURL, current, lang string) (*Info, error) {
	b, err := get(manifestURL, 64*1024, current)
	if err != nil {
		return nil, err
	}
	info := Parse(b, manifestURL, lang, IsLoopback(manifestURL))
	if info == nil || !IsNewer(info.Version, current) {
		return nil, nil
	}
	return info, nil
}

// Download baja el archivo, comprueba la huella y devuelve su contenido (solo si coincide).
func Download(info *Info, current string) ([]byte, error) {
	b, err := get(info.URL, 150<<20, current)
	if err != nil {
		return nil, err
	}
	sum := sha256.Sum256(b)
	if hex.EncodeToString(sum[:]) != info.SHA256 {
		return nil, errors.New("la descarga no coincide con la huella publicada")
	}
	return b, nil
}
