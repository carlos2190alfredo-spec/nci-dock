//go:build windows

package registry

import (
	"errors"
	"syscall"
	"unsafe"
)

var (
	crypt32       = syscall.NewLazyDLL("crypt32.dll")
	kernel32      = syscall.NewLazyDLL("kernel32.dll")
	procProtect   = crypt32.NewProc("CryptProtectData")
	procUnprotect = crypt32.NewProc("CryptUnprotectData")
	procLocalFree = kernel32.NewProc("LocalFree")
	entropy       = []byte("NCI Dock registry v1")
)

type dataBlob struct {
	cbData uint32
	pbData *byte
}

func blob(b []byte) *dataBlob {
	if len(b) == 0 {
		return &dataBlob{}
	}
	return &dataBlob{cbData: uint32(len(b)), pbData: &b[0]}
}

func call(proc *syscall.LazyProc, in []byte) ([]byte, error) {
	var out dataBlob
	e := blob(entropy)
	r, _, err := proc.Call(uintptr(unsafe.Pointer(blob(in))), 0, uintptr(unsafe.Pointer(e)), 0, 0, 1 /* CRYPTPROTECT_UI_FORBIDDEN */, uintptr(unsafe.Pointer(&out)))
	if r == 0 {
		return nil, errors.New("DPAPI: " + err.Error())
	}
	defer procLocalFree.Call(uintptr(unsafe.Pointer(out.pbData)))
	res := make([]byte, out.cbData)
	copy(res, unsafe.Slice(out.pbData, out.cbData))
	return res, nil
}

// protect cifra con DPAPI: solo este usuario de Windows, en este equipo, puede descifrarlo.
func protect(b []byte) ([]byte, error)   { return call(procProtect, b) }
func unprotect(b []byte) ([]byte, error) { return call(procUnprotect, b) }
