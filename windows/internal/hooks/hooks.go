// Package hooks conecta NCI Dock con los hooks oficiales de Claude Code (~/.claude/settings.json) y de Codex
// (~/.codex/hooks.json). Antes de tocar un archivo guarda una copia, combina sin pisar los hooks de la persona
// y, si el archivo no se puede interpretar, no lo modifica.
package hooks

import (
	"bytes"
	"encoding/json"
	"errors"
	"fmt"
	"os"
	"path/filepath"
	"strings"
	"time"

	"ncidock/internal/paths"
)

const marker = "ncidock-hook"
const codexDescription = "Hooks de usuario. Las entradas con ncidock-hook las gestiona NCI Dock."

var claudeEvents = []string{"SessionStart", "SessionEnd", "UserPromptSubmit", "PreToolUse", "PostToolUse", "PostToolUseFailure", "PermissionRequest", "PermissionDenied", "Notification", "Stop"}
var codexEvents = []string{"SessionStart", "SessionEnd", "UserPromptSubmit", "PreToolUse", "PostToolUse", "PermissionRequest", "Stop", "Interrupt"}

type Installer struct {
	HookExe string // ruta de ncidock-hook.exe
	Home    string // carpeta del usuario (se puede sustituir en las pruebas)
	Backups string
}

func New(hookExe string) *Installer {
	return &Installer{HookExe: hookExe, Home: paths.Home(), Backups: filepath.Join(paths.Dir(), "backups")}
}

func (i *Installer) ClaudeSettings() string { return filepath.Join(i.Home, ".claude", "settings.json") }
func (i *Installer) CodexHooks() string {
	if h := os.Getenv("CODEX_HOME"); h != "" {
		return filepath.Join(h, "hooks.json")
	}
	return filepath.Join(i.Home, ".codex", "hooks.json")
}

// command usa barras normales: funcionan igual desde cmd, PowerShell y Git Bash (con \ el intérprete las pierde).
func (i *Installer) command(agent string) string {
	return `"` + strings.ReplaceAll(i.HookExe, `\`, "/") + `" ` + agent
}

type Status struct{ Claude, Codex bool }

func (i *Installer) Status() Status {
	return Status{Claude: contains(i.ClaudeSettings()), Codex: contains(i.CodexHooks())}
}

// contains mira los manejadores de verdad (no el texto suelto: la descripción también nombra a ncidock-hook).
func contains(path string) bool {
	root, err := load(path)
	if err != nil {
		return false
	}
	hooks, _ := root["hooks"].(map[string]any)
	for _, v := range hooks {
		for _, g := range asGroups(v) {
			gm, _ := g.(map[string]any)
			hs, _ := gm["hooks"].([]any)
			for _, h := range hs {
				hm, _ := h.(map[string]any)
				if c, _ := hm["command"].(string); strings.Contains(c, marker) {
					return true
				}
			}
		}
	}
	return false
}

func (i *Installer) InstallClaude() error {
	return i.install(i.ClaudeSettings(), claudeEvents, func(ev string) map[string]any {
		t := 5
		if ev == "PermissionRequest" {
			t = 595
		}
		return map[string]any{"type": "command", "command": i.command("claude"), "timeout": t}
	}, "")
}

func (i *Installer) InstallCodex() error {
	return i.install(i.CodexHooks(), codexEvents, func(ev string) map[string]any {
		h := map[string]any{"type": "command", "command": i.command("codex")}
		if ev == "PermissionRequest" {
			h["timeout"] = 595
		} else {
			h["async"] = true
			if ev == "SessionEnd" || ev == "Interrupt" {
				h["timeout"] = 1
			} else {
				h["timeout"] = 5
			}
		}
		return h
	}, codexDescription)
}

func (i *Installer) UninstallClaude() error { return i.uninstall(i.ClaudeSettings(), true) }
func (i *Installer) UninstallCodex() error  { return i.uninstall(i.CodexHooks(), false) }

func (i *Installer) install(path string, events []string, handler func(string) map[string]any, description string) error {
	root, err := load(path)
	if err != nil {
		return err
	}
	if err := i.backup(path); err != nil {
		return err
	}
	hooks, isObj := root["hooks"].(map[string]any)
	if hooks == nil {
		if _, exists := root["hooks"]; exists && !isObj && root["hooks"] != nil {
			// Forma inesperada: no se sobrescribe el trabajo de la persona.
			return errors.New(`"hooks" en ` + path + " no es un objeto; no se modificó")
		}
		hooks = map[string]any{}
	}
	for _, ev := range events {
		groups := stripOurs(asGroups(hooks[ev]))
		groups = append(groups, map[string]any{"hooks": []any{handler(ev)}})
		hooks[ev] = groups
	}
	root["hooks"] = hooks
	if description != "" && root["description"] == nil {
		root["description"] = description
	}
	return write(path, root)
}

func (i *Installer) uninstall(path string, dropEmpty bool) error {
	if _, err := os.Stat(path); err != nil {
		return nil
	}
	root, err := load(path)
	if err != nil {
		return err
	}
	if err := i.backup(path); err != nil {
		return err
	}
	if hooks, ok := root["hooks"].(map[string]any); ok {
		for ev, v := range hooks {
			g := stripOurs(asGroups(v))
			if len(g) == 0 {
				delete(hooks, ev)
			} else {
				hooks[ev] = g
			}
		}
		if len(hooks) == 0 && dropEmpty {
			delete(root, "hooks")
		} else {
			root["hooks"] = hooks
		}
	}
	if d, _ := root["description"].(string); d == codexDescription {
		delete(root, "description") // la nuestra deja de hacer falta
	}
	return write(path, root)
}

func asGroups(v any) []any { g, _ := v.([]any); return g }

// stripOurs quita de cada grupo los manejadores de NCI Dock y elimina los grupos que quedan vacíos.
func stripOurs(groups []any) []any {
	out := []any{}
	for _, g := range groups {
		gm, ok := g.(map[string]any)
		if !ok {
			out = append(out, g)
			continue
		}
		hs, has := gm["hooks"].([]any)
		var keep []any
		for _, h := range hs {
			if hm, ok := h.(map[string]any); ok {
				if c, _ := hm["command"].(string); strings.Contains(c, marker) {
					continue
				}
			}
			keep = append(keep, h)
		}
		if has && len(keep) == 0 {
			continue
		}
		if has {
			gm["hooks"] = keep
		}
		out = append(out, gm)
	}
	return out
}

func load(path string) (map[string]any, error) {
	b, err := os.ReadFile(path)
	if os.IsNotExist(err) || (err == nil && len(strings.TrimSpace(string(b))) == 0) {
		return map[string]any{}, nil
	}
	if err != nil {
		return nil, err
	}
	var m map[string]any
	// UseNumber: los números que no son nuestros se conservan tal cual (con float64 se perdería precisión en enteros grandes).
	dec := json.NewDecoder(bytes.NewReader(b))
	dec.UseNumber()
	if dec.Decode(&m) != nil || m == nil || dec.More() {
		return nil, errors.New("no se pudo interpretar " + path + "; no se modificó")
	}
	return m, nil
}

func (i *Installer) backup(path string) error {
	b, err := os.ReadFile(path)
	if os.IsNotExist(err) {
		return nil
	}
	if err != nil {
		return err
	}
	if err := os.MkdirAll(i.Backups, 0o700); err != nil {
		return err
	}
	name := fmt.Sprintf("%s-%s-%s", time.Now().Format("20060102-150405"), filepath.Base(filepath.Dir(path)), filepath.Base(path))
	return os.WriteFile(filepath.Join(i.Backups, name), b, 0o600)
}

func write(path string, root map[string]any) error {
	b, err := json.MarshalIndent(root, "", "  ")
	if err != nil {
		return err
	}
	if err := os.MkdirAll(filepath.Dir(path), 0o755); err != nil {
		return err
	}
	tmp := path + ".ncidock.tmp"
	if err := os.WriteFile(tmp, append(b, '\n'), 0o644); err != nil {
		return err
	}
	return os.Rename(tmp, path)
}
