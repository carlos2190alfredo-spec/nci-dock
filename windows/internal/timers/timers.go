// Package timers es el servicio de temporizadores y ciclos Pomodoro del dock.
package timers

import (
	"fmt"
	"sync"
	"time"

	"ncidock/internal/dockcrypto"
	"ncidock/internal/wire"
)

type Service struct {
	mu       sync.Mutex
	timers   []*wire.DockTimer
	Now      func() float64
	OnChange func()
}

func New() *Service {
	return &Service{Now: func() float64 { return float64(time.Now().UnixNano()) / 1e9 }}
}

func id() string { return fmt.Sprintf("%x", dockcrypto.RandomBytes(6)) }

func (s *Service) changed() {
	if s.OnChange != nil {
		go s.OnChange()
	}
}

// Command ejecuta start | pause | resume | cancel | pomodoro.
func (s *Service) Command(action, timerID string, minutes float64, label, alertOn string) {
	s.mu.Lock()
	now := s.Now()
	switch action {
	case "start":
		if minutes <= 0 || minutes > 24*60 {
			s.mu.Unlock()
			return
		}
		s.cancelAllLocked()
		if label == "" {
			label = "Temporizador"
		}
		end := now + minutes*60
		s.timers = append(s.timers, &wire.DockTimer{ID: id(), Label: wire.Truncated(label, 40), DurationSec: minutes * 60, State: "running", EndsAt: &end,
			RemainingSec: minutes * 60, AlertOn: normAlert(alertOn), Origin: "dock", UpdatedAt: now})
	case "pomodoro":
		s.cancelAllLocked()
		s.timers = append(s.timers, s.phaseLocked(1, "focus", normAlert(alertOn), now))
	case "pause", "resume", "cancel":
		for _, t := range s.timers {
			if t.ID != timerID {
				continue
			}
			switch {
			case action == "pause" && t.State == "running":
				t.RemainingSec = max(0, *t.EndsAt-now)
				t.State, t.EndsAt = "paused", nil
			case action == "resume" && t.State == "paused":
				e := now + t.RemainingSec
				t.State, t.EndsAt = "running", &e
			case action == "cancel":
				t.State = "cancelled"
			}
			t.UpdatedAt = now
		}
	}
	s.mu.Unlock()
	s.changed()
}

func normAlert(a string) string {
	if a == "mac" || a == "both" {
		return a
	}
	return "dock"
}

func (s *Service) cancelAllLocked() {
	for _, t := range s.timers {
		if t.State == "running" || t.State == "paused" {
			t.State = "cancelled"
		}
	}
}

// phaseLocked crea la fase del ciclo: 25 min de enfoque, 5 de descanso y 15 al final del cuarto bloque.
func (s *Service) phaseLocked(cycle int, phase, alertOn string, now float64) *wire.DockTimer {
	min, label := 25.0, "Enfoque"
	if phase == "break" {
		label, min = "Descanso", 5
		if cycle == 4 {
			min = 15
		}
	}
	end := now + min*60
	cycles := 4
	return &wire.DockTimer{ID: id(), Label: label, DurationSec: min * 60, State: "running", EndsAt: &end, RemainingSec: min * 60, AlertOn: alertOn, Origin: "dock",
		UpdatedAt: now, Phase: &phase, Cycle: &cycle, Cycles: &cycles}
}

// Tick marca como terminados los vencidos y encadena las fases del Pomodoro. Se llama cada segundo.
func (s *Service) Tick() {
	s.mu.Lock()
	now := s.Now()
	dirty := false
	var add []*wire.DockTimer
	for _, t := range s.timers {
		if t.State == "running" && t.EndsAt != nil && now >= *t.EndsAt {
			t.State, t.UpdatedAt, dirty = "finished", now, true
			if t.Phase != nil && t.Cycle != nil {
				switch {
				case *t.Phase == "focus":
					add = append(add, s.phaseLocked(*t.Cycle, "break", t.AlertOn, now))
				case *t.Cycle < 4:
					add = append(add, s.phaseLocked(*t.Cycle+1, "focus", t.AlertOn, now))
				}
			}
		}
	}
	s.timers = append(s.timers, add...)
	// Los terminados o cancelados dejan de mostrarse a los 10 minutos.
	kept := s.timers[:0]
	for _, t := range s.timers {
		if (t.State == "finished" || t.State == "cancelled") && now-t.UpdatedAt > 600 {
			dirty = true
			continue
		}
		kept = append(kept, t)
	}
	s.timers = kept
	s.mu.Unlock()
	if dirty {
		s.changed()
	}
}

func (s *Service) Snapshot() []wire.DockTimer {
	s.mu.Lock()
	defer s.mu.Unlock()
	out := make([]wire.DockTimer, 0, len(s.timers))
	for _, t := range s.timers {
		if t.State != "cancelled" {
			out = append(out, *t)
		}
	}
	return out
}
