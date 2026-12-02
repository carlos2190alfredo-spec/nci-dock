package timers

import "testing"

func TestStartPauseResumeCancel(t *testing.T) {
	s := New()
	now := 1000.0
	s.Now = func() float64 { return now }
	s.Command("start", "", 25, "Enfoque", "dock")
	tm := s.Snapshot()
	if len(tm) != 1 || tm[0].State != "running" || *tm[0].EndsAt != 1000+1500 {
		t.Fatalf("inicio: %+v", tm)
	}
	now += 600
	s.Command("pause", tm[0].ID, 0, "", "")
	if p := s.Snapshot()[0]; p.State != "paused" || p.RemainingSec != 900 {
		t.Fatalf("pausa: %+v", p)
	}
	now += 5000 // en pausa no corre
	s.Command("resume", tm[0].ID, 0, "", "")
	if r := s.Snapshot()[0]; r.State != "running" || *r.EndsAt != now+900 {
		t.Fatalf("reanudar: %+v", r)
	}
	s.Command("cancel", tm[0].ID, 0, "", "")
	if len(s.Snapshot()) != 0 {
		t.Fatal("cancelado")
	}
	s.Command("start", "", 0, "x", "")
	s.Command("start", "", 99999, "x", "")
	if len(s.Snapshot()) != 0 {
		t.Fatal("duraciones no válidas")
	}
}

func TestPomodoroChainsPhases(t *testing.T) {
	s := New()
	now := 0.0
	s.Now = func() float64 { return now }
	s.Command("pomodoro", "", 0, "", "dock")
	step := func() []string {
		now += 31 * 60
		s.Tick()
		var out []string
		for _, t := range s.Snapshot() {
			if t.State == "running" {
				out = append(out, *t.Phase)
			}
		}
		return out
	}
	if got := step(); len(got) != 1 || got[0] != "break" {
		t.Fatalf("tras el enfoque viene el descanso: %v", got)
	}
	if got := step(); len(got) != 1 || got[0] != "focus" {
		t.Fatalf("tras el descanso, otro enfoque: %v", got)
	}
}
