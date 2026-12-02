// Package wire define los mensajes que viajan entre el equipo y el teléfono. Espejo de
// mac/Sources/DockCore/Models.swift y android/.../net/Models.kt: los nombres de campo no se pueden cambiar.
package wire

import (
	"encoding/json"
	"strings"
)

const (
	ServiceType = "_ncidock._tcp"
	DefaultPort = 47420
	MaxFrame    = 512 * 1024
)

type AgentSession struct {
	Key          string   `json:"key"`
	Agent        string   `json:"agent"` // claude | codex
	SessionID    string   `json:"sessionId"`
	Project      string   `json:"project"`
	Cwd          string   `json:"cwd"`
	State        string   `json:"state"` // working | waitingInput | permission | finished | disconnected | unknown
	LastActivity float64  `json:"lastActivity"`
	LastEvent    string   `json:"lastEvent"`
	Source       string   `json:"source"`
	Detail       *string  `json:"detail,omitempty"`
	Surface      *string  `json:"surface,omitempty"`
	Effort       *string  `json:"effort,omitempty"`
	Mode         *string  `json:"mode,omitempty"`
	Model        *string  `json:"model,omitempty"`
	TurnStarted  *float64 `json:"turnStartedAt,omitempty"`
	DoneAt       *float64 `json:"doneAt,omitempty"`
	TurnSec      *float64 `json:"turnSec,omitempty"`
}

type OpenTarget struct {
	Precision string `json:"precision"`
	Label     string `json:"label"`
}

type QuestionOption struct {
	Label       string `json:"label"`
	Description string `json:"description"`
}

type QuestionSpec struct {
	Question    string           `json:"question"`
	Header      string           `json:"header"`
	MultiSelect bool             `json:"multiSelect"`
	Options     []QuestionOption `json:"options"`
}

type PendingRequest struct {
	ID                string         `json:"id"`
	Agent             string         `json:"agent"`
	SessionKey        string         `json:"sessionKey"`
	SessionID         string         `json:"sessionId"`
	Project           string         `json:"project"`
	Cwd               string         `json:"cwd"`
	Kind              string         `json:"kind"` // permission | question | idle
	Title             string         `json:"title"`
	ToolName          *string        `json:"toolName,omitempty"`
	Summary           string         `json:"summary"`
	FullAction        string         `json:"fullAction"`
	CreatedAt         float64        `json:"createdAt"`
	Status            string         `json:"status"` // pending | allowed | denied | resolvedElsewhere | expired
	CanDecideFromDock bool           `json:"canDecideFromDock"`
	OpenTarget        OpenTarget     `json:"openTarget"`
	Questions         []QuestionSpec `json:"questions,omitempty"`
	Partial           bool           `json:"partial,omitempty"`
}

type MacMetrics struct {
	ReadAt            float64 `json:"readAt"`
	BatteryPercent    *int    `json:"batteryPercent,omitempty"`
	Charging          *bool   `json:"charging,omitempty"`
	OnAC              *bool   `json:"onAC,omitempty"`
	CPUPercent        float64 `json:"cpuPercent"`
	MemoryPressure    string  `json:"memoryPressure"` // normal | warning | critical
	MemoryUsedPercent float64 `json:"memoryUsedPercent"`
	Thermal           string  `json:"thermal"`
	UptimeSec         float64 `json:"uptimeSec"`
}

type ProcessUsage struct {
	Name       string  `json:"name"`
	CPUPercent float64 `json:"cpuPercent"`
	MemoryMB   float64 `json:"memoryMB"`
}

type DockTimer struct {
	ID           string   `json:"id"`
	Label        string   `json:"label"`
	DurationSec  float64  `json:"durationSec"`
	State        string   `json:"state"` // running | paused | finished | cancelled
	EndsAt       *float64 `json:"endsAt,omitempty"`
	RemainingSec float64  `json:"remainingSec"`
	AlertOn      string   `json:"alertOn"`
	Origin       string   `json:"origin"`
	UpdatedAt    float64  `json:"updatedAt"`
	Phase        *string  `json:"phase,omitempty"`
	Cycle        *int     `json:"cycle,omitempty"`
	Cycles       *int     `json:"cycles,omitempty"`
}

type Integration struct {
	ID     string `json:"id"`
	Name   string `json:"name"`
	Status string `json:"status"` // connected | needsSetup | unavailable | denied
	Note   string `json:"note"`
}

type SystemInfo struct {
	Cores           []float64 `json:"cores"`
	CPUHistory      []float64 `json:"cpuHistory"`
	NetHistory      []float64 `json:"netHistory"`
	NetDownBps      float64   `json:"netDownBps"`
	NetUpBps        float64   `json:"netUpBps"`
	DiskFreeGB      *float64  `json:"diskFreeGB,omitempty"`
	DiskTotalGB     *float64  `json:"diskTotalGB,omitempty"`
	MemAppGB        float64   `json:"memAppGB"`
	MemWiredGB      float64   `json:"memWiredGB"`
	MemCompressedGB float64   `json:"memCompressedGB"`
	MemTotalGB      float64   `json:"memTotalGB"`
}

type ControlState struct {
	Volume           *int  `json:"volume,omitempty"`
	OutputMuted      *bool `json:"outputMuted,omitempty"`
	MicMuted         *bool `json:"micMuted,omitempty"`
	MediaKeysAllowed bool  `json:"mediaKeysAllowed"`
}

type DockAction struct {
	ID     string `json:"id"`
	Kind   string `json:"kind"` // mic | mute | lock | app | shortcut
	Title  string `json:"title"`
	Active *bool  `json:"active,omitempty"`
}

type RemoteState struct {
	Enabled bool `json:"enabled"`
	Allowed bool `json:"allowed"`
}

type Snapshot struct {
	Seq           int              `json:"seq"`
	ServerTime    float64          `json:"serverTime"`
	MacName       string           `json:"macName"`
	MacState      string           `json:"macState"`
	Agents        []AgentSession   `json:"agents"`
	Requests      []PendingRequest `json:"requests"`
	Metrics       *MacMetrics      `json:"metrics,omitempty"`
	Timers        []DockTimer      `json:"timers"`
	Integrations  []Integration    `json:"integrations"`
	System        *SystemInfo      `json:"system,omitempty"`
	Controls      *ControlState    `json:"controls,omitempty"`
	Actions       []DockAction     `json:"actions,omitempty"`
	Remote        *RemoteState     `json:"remote,omitempty"`
	KeepAwake     *bool            `json:"keepAwake,omitempty"`
	TrustUntil    *float64         `json:"trustUntil,omitempty"`
	AllowBypass   *bool            `json:"allowBypass,omitempty"`
	HelperVersion string           `json:"helperVersion,omitempty"`
}

// Normalize garantiza que las listas obligatorias salgan como [] y nunca como null (el teléfono no lo admite).
func (s *Snapshot) Normalize() {
	if s.Agents == nil {
		s.Agents = []AgentSession{}
	}
	if s.Requests == nil {
		s.Requests = []PendingRequest{}
	}
	if s.Timers == nil {
		s.Timers = []DockTimer{}
	}
	if s.Integrations == nil {
		s.Integrations = []Integration{}
	}
}

type DecisionRecord struct {
	ID      string  `json:"id"`
	At      float64 `json:"at"`
	Agent   string  `json:"agent"`
	Project string  `json:"project"`
	Title   string  `json:"title"`
	Summary string  `json:"summary"`
	Outcome string  `json:"outcome"` // allowed | denied | answered | elsewhere | expired
	Via     string  `json:"via"`
}

// ClientCommand: lista cerrada de órdenes del teléfono. Los campos desconocidos se ignoran.
type ClientCommand struct {
	Type        string   `json:"type"`
	RequestID   string   `json:"requestId"`
	Decision    string   `json:"decision"`
	TimerAction string   `json:"timerAction"`
	TimerID     string   `json:"timerId"`
	Minutes     float64  `json:"minutes"`
	Label       string   `json:"label"`
	AlertOn     string   `json:"alertOn"`
	MediaAction string   `json:"mediaAction"`
	Key         string   `json:"key"`
	Level       *int     `json:"level"`
	ActionID    string   `json:"actionId"`
	Op          string   `json:"op"`
	Answers     []string `json:"answers"`
	Mode        string   `json:"mode"`
	Agent       string   `json:"agent"`
	AppVersion  string   `json:"appVersion"`
	Lang        string   `json:"lang"`
}

type ServerMessage struct {
	Type      string            `json:"type"`
	Snapshot  *Snapshot         `json:"snapshot,omitempty"`
	Processes []ProcessUsage    `json:"processes,omitempty"`
	OK        *bool             `json:"ok,omitempty"`
	Message   string            `json:"message,omitempty"`
	RequestID string            `json:"requestId,omitempty"`
	Apps      *[]struct{}       `json:"apps,omitempty"`
	Installed *[]struct{}       `json:"installed,omitempty"`
	History   *[]DecisionRecord `json:"history,omitempty"`
}

func Ack(ok bool, message string) ServerMessage {
	return ServerMessage{Type: "ack", OK: &ok, Message: message}
}

func Truncated(s string, n int) string {
	r := []rune(strings.TrimSpace(s))
	if len(r) <= n {
		return string(r)
	}
	return string(r[:n-1]) + "…"
}

func Marshal(v any) []byte   { b, _ := json.Marshal(v); return b }
func Str(s string) *string   { return &s }
func Flt(f float64) *float64 { return &f }
func Int(i int) *int         { return &i }
func Bool(b bool) *bool      { return &b }
