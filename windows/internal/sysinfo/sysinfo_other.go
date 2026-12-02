//go:build !windows

package sysinfo

import (
	"fmt"
	"os"
	"sync"
	"time"
)

// Dev es la versión de desarrollo (fuera de Windows): datos de ejemplo y acciones que solo se anotan.
// Sirve para probar el protocolo con el teléfono desde otro sistema; no se incluye en el programa de Windows.
type Dev struct {
	mu      sync.Mutex
	Actions []string
	start   time.Time
}

func NewSystem() System { return &Dev{start: time.Now()} }

func (d *Dev) Sample() Reading {
	t := float64(time.Since(d.start).Seconds())
	pct, charging, ac := 76, true, true
	free, total := 212.0, 500.0
	return Reading{CPUPercent: 18 + 10*sin(t/7), MemoryUsedPercent: 54 + 4*sin(t/11), MemTotalGB: 16, MemUsedGB: 8.6,
		BatteryPercent: &pct, Charging: &charging, OnAC: &ac, DiskFreeGB: &free, DiskTotalGB: &total, UptimeSec: 3 * 86400}
}

func sin(x float64) float64 { // aproximación suficiente para un dato de ejemplo
	x -= float64(int(x/6.2831853)) * 6.2831853
	if x > 3.14159 {
		return -sin(x - 3.14159)
	}
	return x * (3.14159 - x) * 4 / (3.14159 * 3.14159) * 1.0
}

func (d *Dev) note(s string) bool {
	d.mu.Lock()
	d.Actions = append(d.Actions, s)
	d.mu.Unlock()
	return true
}
func (d *Dev) MediaKey(k string) bool { return d.note("mediakey:" + k) }
func (d *Dev) LockScreen() error      { d.note("lock"); return nil }
func (d *Dev) Power(op string) error  { d.note("power:" + op); return nil }
func (d *Dev) KeepAwake(on bool)      { d.note(fmt.Sprintf("keepawake:%v", on)) }
func (d *Dev) Name() string           { h, _ := os.Hostname(); return h }
