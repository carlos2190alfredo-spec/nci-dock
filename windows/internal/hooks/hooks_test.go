package hooks

import (
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func newInstaller(t *testing.T) *Installer {
	d := t.TempDir()
	return &Installer{HookExe: `C:\Users\Ana\AppData\Local\Programs\NCIDock\ncidock-hook.exe`, Home: d, Backups: filepath.Join(d, "backups")}
}

func TestInstallMergesWithoutOverwritingAndBacksUp(t *testing.T) {
	i := newInstaller(t)
	_ = os.MkdirAll(filepath.Dir(i.ClaudeSettings()), 0o755)
	orig := `{"model":"opus","hooks":{"Stop":[{"hooks":[{"type":"command","command":"mi-script.sh"}]}]}}`
	_ = os.WriteFile(i.ClaudeSettings(), []byte(orig), 0o644)
	if err := i.InstallClaude(); err != nil {
		t.Fatal(err)
	}
	b, _ := os.ReadFile(i.ClaudeSettings())
	s := string(b)
	if !strings.Contains(s, "mi-script.sh") || !strings.Contains(s, `"model": "opus"`) {
		t.Fatal("no debe pisar lo que ya había")
	}
	if !strings.Contains(s, "C:/Users/Ana/AppData/Local/Programs/NCIDock/ncidock-hook.exe") || strings.Contains(s, `\\`) {
		t.Fatalf("la ruta debe usar barras normales: %s", s)
	}
	files, _ := os.ReadDir(i.Backups)
	if len(files) != 1 {
		t.Fatal("copia de seguridad previa")
	}
	if got, _ := os.ReadFile(filepath.Join(i.Backups, files[0].Name())); string(got) != orig {
		t.Fatal("la copia debe ser el original")
	}
	_ = i.InstallClaude() // idempotente: no duplica
	b, _ = os.ReadFile(i.ClaudeSettings())
	if strings.Count(string(b), "ncidock-hook") != len(claudeEvents) {
		t.Fatalf("un manejador por evento: %d", strings.Count(string(b), "ncidock-hook"))
	}
	if !i.Status().Claude || i.Status().Codex {
		t.Fatal("estado")
	}
}

func TestUninstallRemovesOnlyOurs(t *testing.T) {
	i := newInstaller(t)
	_ = os.MkdirAll(filepath.Dir(i.CodexHooks()), 0o755)
	_ = os.WriteFile(i.CodexHooks(), []byte(`{"hooks":{"Stop":[{"hooks":[{"type":"command","command":"otro"}]}]}}`), 0o644)
	_ = i.InstallCodex()
	if err := i.UninstallCodex(); err != nil {
		t.Fatal(err)
	}
	b, _ := os.ReadFile(i.CodexHooks())
	if strings.Contains(string(b), marker) || !strings.Contains(string(b), `"otro"`) {
		t.Fatalf("solo se quitan los nuestros: %s", b)
	}
	if i.Status().Codex {
		t.Fatal("estado tras quitar")
	}
}

func TestUnreadableFileIsLeftUntouched(t *testing.T) {
	i := newInstaller(t)
	_ = os.MkdirAll(filepath.Dir(i.ClaudeSettings()), 0o755)
	_ = os.WriteFile(i.ClaudeSettings(), []byte("{esto no es json"), 0o644)
	if err := i.InstallClaude(); err == nil {
		t.Fatal("debe fallar")
	}
	if b, _ := os.ReadFile(i.ClaudeSettings()); string(b) != "{esto no es json" {
		t.Fatal("no debe modificarse")
	}
	if err := New("x").UninstallClaude(); err != nil && !os.IsNotExist(err) {
		t.Log("sin archivo: se ignora")
	}
}

func TestBigIntegersAreKeptAndOddShapesAreNotOverwritten(t *testing.T) {
	i := newInstaller(t)
	_ = os.MkdirAll(filepath.Dir(i.ClaudeSettings()), 0o755)
	original := `{"id": 12345678901234567890, "hooks": {}}`
	_ = os.WriteFile(i.ClaudeSettings(), []byte(original), 0o644)
	if err := i.InstallClaude(); err != nil {
		t.Fatal(err)
	}
	if b, _ := os.ReadFile(i.ClaudeSettings()); !strings.Contains(string(b), "12345678901234567890") {
		t.Fatalf("un entero grande de la persona no debe alterarse: %s", b)
	}
	odd := `{"hooks": ["algo", "que", "no", "es", "un", "objeto"]}`
	_ = os.WriteFile(i.ClaudeSettings(), []byte(odd), 0o644)
	if err := i.InstallClaude(); err == nil {
		t.Fatal("con una forma inesperada debe negarse en vez de sobrescribir")
	}
	if b, _ := os.ReadFile(i.ClaudeSettings()); string(b) != odd {
		t.Fatal("el archivo no debe modificarse")
	}
}

func TestTrailingGarbageIsNotRewritten(t *testing.T) {
	i := newInstaller(t)
	_ = os.MkdirAll(filepath.Dir(i.ClaudeSettings()), 0o755)
	bad := `{"hooks": {}} basura`
	_ = os.WriteFile(i.ClaudeSettings(), []byte(bad), 0o644)
	if err := i.InstallClaude(); err == nil {
		t.Fatal("un archivo con datos sobrantes no se debe reescribir")
	}
	if b, _ := os.ReadFile(i.ClaudeSettings()); string(b) != bad {
		t.Fatal("no debe modificarse")
	}
}
