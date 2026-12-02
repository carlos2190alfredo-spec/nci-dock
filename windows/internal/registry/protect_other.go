//go:build !windows

package registry

// Fuera de Windows (solo desarrollo y pruebas) el archivo queda con permisos 0600 y sin cifrar.
func protect(b []byte) ([]byte, error)   { return b, nil }
func unprotect(b []byte) ([]byte, error) { return b, nil }
