// Package paths decide dónde guarda NCI Dock sus archivos.
package paths

import (
	"os"
	"path/filepath"
	"runtime"
)

// Dir es la carpeta de datos: %LOCALAPPDATA%\NCIDock en Windows (NCIDOCK_HOME la sustituye, para pruebas).
func Dir() string {
	if d := os.Getenv("NCIDOCK_HOME"); d != "" {
		return d
	}
	if runtime.GOOS == "windows" {
		if d := os.Getenv("LOCALAPPDATA"); d != "" {
			return filepath.Join(d, "NCIDock")
		}
	}
	h, _ := os.UserHomeDir()
	return filepath.Join(h, ".ncidock")
}

func Home() string { h, _ := os.UserHomeDir(); return h }
