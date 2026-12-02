// Package sysinfo reúne lo que depende del sistema operativo: métricas, teclas multimedia, bloqueo y energía.
// La versión de Windows usa solo llamadas básicas de la API; fuera de Windows hay una versión de desarrollo.
package sysinfo

import "ncidock/internal/wire"

// Reading son las métricas del equipo en un instante.
type Reading struct {
	CPUPercent        float64
	MemoryUsedPercent float64
	MemTotalGB        float64
	MemUsedGB         float64
	BatteryPercent    *int
	Charging          *bool
	OnAC              *bool
	DiskFreeGB        *float64
	DiskTotalGB       *float64
	UptimeSec         float64
}

// System es lo que la app necesita del sistema operativo.
type System interface {
	Sample() Reading
	MediaKey(key string) bool // playpause | next | prev | volup | voldown | mute
	LockScreen() error
	Power(op string) error // sleep | restart | shutdown
	KeepAwake(on bool)
	Name() string // nombre del equipo
}

// Metrics convierte una lectura en el mensaje que entiende el teléfono.
func Metrics(r Reading, now float64) *wire.MacMetrics {
	pressure := "normal"
	switch {
	case r.MemoryUsedPercent >= 95:
		pressure = "critical"
	case r.MemoryUsedPercent >= 85:
		pressure = "warning"
	}
	return &wire.MacMetrics{ReadAt: now, BatteryPercent: r.BatteryPercent, Charging: r.Charging, OnAC: r.OnAC, CPUPercent: r.CPUPercent,
		MemoryPressure: pressure, MemoryUsedPercent: r.MemoryUsedPercent, Thermal: "nominal", UptimeSec: r.UptimeSec}
}
