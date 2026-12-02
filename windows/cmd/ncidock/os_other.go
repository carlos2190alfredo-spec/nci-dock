//go:build !windows

package main

import (
	"fmt"
	"os"
	"os/exec"
	"path/filepath"
	"sync/atomic"
)

// Fuera de Windows este programa es solo para desarrollo y pruebas del protocolo.
func exeSuffix() string { return "" }

func openURL(u string) { fmt.Println("Panel:", u); _ = exec.Command("open", u).Start() }

func openFolder(path string) { fmt.Println("Carpeta:", filepath.Dir(path)) }

func downloadsDir() string { return filepath.Join(os.Getenv("HOME"), "Downloads") }

var auto atomic.Bool

func autoStartEnabled() bool     { return auto.Load() }
func setAutoStart(on bool) error { auto.Store(on); return nil }
func systemLang() string         { return "en" }
func fatal(msg string)           { fmt.Fprintln(os.Stderr, msg); os.Exit(1) }
