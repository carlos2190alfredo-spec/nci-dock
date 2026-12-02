//go:build windows

package main

import (
	"os"
	"os/exec"
	"path/filepath"
	"syscall"
	"unsafe"
)

func exeSuffix() string { return ".exe" }

func run(name string, args ...string) error {
	c := exec.Command(name, args...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	return c.Run()
}

// openURL abre la dirección con el navegador predeterminado.
func openURL(u string) { _ = run("rundll32.exe", "url.dll,FileProtocolHandler", u) }

func openFolder(path string) {
	_ = exec.Command("explorer.exe", "/select,"+filepath.FromSlash(path)).Start()
}

func downloadsDir() string { return filepath.Join(os.Getenv("USERPROFILE"), "Downloads") }

const runKey = `HKCU\Software\Microsoft\Windows\CurrentVersion\Run`

func autoStartEnabled() bool { return run("reg.exe", "query", runKey, "/v", "NCIDock") == nil }

// setAutoStart usa la clave «Run» del usuario actual: no necesita permisos de administrador.
func setAutoStart(on bool) error {
	if !on {
		_ = run("reg.exe", "delete", runKey, "/v", "NCIDock", "/f")
		return nil
	}
	exe, err := os.Executable()
	if err != nil {
		return err
	}
	return run("reg.exe", "add", runKey, "/v", "NCIDock", "/t", "REG_SZ", "/d", `"`+exe+`" --no-browser`, "/f")
}

func systemLang() string {
	var buf [85]uint16
	r, _, _ := syscall.NewLazyDLL("kernel32.dll").NewProc("GetUserDefaultLocaleName").Call(uintptr(unsafe.Pointer(&buf[0])), uintptr(len(buf)))
	if r == 0 {
		return "en"
	}
	return syscall.UTF16ToString(buf[:])
}

func fatal(msg string) {
	// Sin consola: se muestra el motivo en una ventana.
	t, _ := syscall.UTF16PtrFromString("NCI Dock")
	m, _ := syscall.UTF16PtrFromString(msg)
	syscall.NewLazyDLL("user32.dll").NewProc("MessageBoxW").Call(0, uintptr(unsafe.Pointer(m)), uintptr(unsafe.Pointer(t)), 0x10)
	os.Exit(1)
}
