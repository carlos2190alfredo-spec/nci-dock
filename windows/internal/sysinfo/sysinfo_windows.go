//go:build windows

package sysinfo

import (
	"errors"
	"os"
	"os/exec"
	"runtime"
	"syscall"
	"time"
	"unsafe"
)

var (
	kernel32 = syscall.NewLazyDLL("kernel32.dll")
	user32   = syscall.NewLazyDLL("user32.dll")

	pGetSystemTimes          = kernel32.NewProc("GetSystemTimes")
	pGlobalMemoryStatusEx    = kernel32.NewProc("GlobalMemoryStatusEx")
	pGetSystemPowerStatus    = kernel32.NewProc("GetSystemPowerStatus")
	pGetDiskFreeSpaceExW     = kernel32.NewProc("GetDiskFreeSpaceExW")
	pGetTickCount64          = kernel32.NewProc("GetTickCount64")
	pSetThreadExecutionState = kernel32.NewProc("SetThreadExecutionState")
	pKeybdEvent              = user32.NewProc("keybd_event")
	pLockWorkStation         = user32.NewProc("LockWorkStation")
)

type win struct {
	lastIdle, lastTotal uint64
	awake               chan bool
}

// NewSystem crea el acceso a Windows. Ninguna función aquí cambia ajustes del sistema por su cuenta.
func NewSystem() System {
	w := &win{awake: make(chan bool, 4)}
	w.cpu() // la primera lectura solo fija el punto de partida
	go w.keepAwakeLoop()
	return w
}

func ft(f [2]uint32) uint64 { return uint64(f[1])<<32 | uint64(f[0]) }

func (w *win) cpu() float64 {
	var idle, kern, user [2]uint32
	r, _, _ := pGetSystemTimes.Call(uintptr(unsafe.Pointer(&idle)), uintptr(unsafe.Pointer(&kern)), uintptr(unsafe.Pointer(&user)))
	if r == 0 {
		return 0
	}
	i, total := ft(idle), ft(kern)+ft(user) // el tiempo de «kernel» incluye el de reposo
	di, dt := i-w.lastIdle, total-w.lastTotal
	w.lastIdle, w.lastTotal = i, total
	if dt == 0 || di > dt {
		return 0
	}
	return 100 * (1 - float64(di)/float64(dt))
}

type memoryStatusEx struct {
	length, memoryLoad                                                                                   uint32
	totalPhys, availPhys, totalPageFile, availPageFile, totalVirtual, availVirtual, availExtendedVirtual uint64
}

type powerStatus struct {
	acLine, batteryFlag, batteryPercent, systemFlag byte
	lifeTime, fullLifeTime                          uint32
}

func (w *win) Sample() Reading {
	r := Reading{CPUPercent: w.cpu()}
	m := memoryStatusEx{length: uint32(unsafe.Sizeof(memoryStatusEx{}))}
	if ok, _, _ := pGlobalMemoryStatusEx.Call(uintptr(unsafe.Pointer(&m))); ok != 0 && m.totalPhys > 0 {
		r.MemoryUsedPercent = float64(m.memoryLoad)
		r.MemTotalGB = float64(m.totalPhys) / (1 << 30)
		r.MemUsedGB = float64(m.totalPhys-m.availPhys) / (1 << 30)
	}
	var p powerStatus
	if ok, _, _ := pGetSystemPowerStatus.Call(uintptr(unsafe.Pointer(&p))); ok != 0 {
		ac := p.acLine == 1
		r.OnAC = &ac
		if p.batteryFlag != 128 && p.batteryPercent <= 100 { // 128 = sin batería
			pct := int(p.batteryPercent)
			r.BatteryPercent = &pct
			ch := p.batteryFlag&8 != 0
			r.Charging = &ch
		}
	}
	drive, _ := syscall.UTF16PtrFromString(os.Getenv("SystemDrive") + `\`)
	var free, total, totalFree uint64
	if ok, _, _ := pGetDiskFreeSpaceExW.Call(uintptr(unsafe.Pointer(drive)), uintptr(unsafe.Pointer(&free)), uintptr(unsafe.Pointer(&total)), uintptr(unsafe.Pointer(&totalFree))); ok != 0 && total > 0 {
		f, t := float64(free)/(1<<30), float64(total)/(1<<30)
		r.DiskFreeGB, r.DiskTotalGB = &f, &t
	}
	if ms, _, _ := pGetTickCount64.Call(); ms > 0 {
		r.UptimeSec = float64(ms) / 1000
	}
	return r
}

// Teclas virtuales de multimedia y volumen (las mismas que las del teclado del equipo).
var keys = map[string]byte{"playpause": 0xB3, "next": 0xB0, "prev": 0xB1, "volup": 0xAF, "voldown": 0xAE, "mute": 0xAD}

func (w *win) MediaKey(k string) bool {
	vk, ok := keys[k]
	if !ok {
		return false
	}
	pKeybdEvent.Call(uintptr(vk), 0, 0, 0)
	time.Sleep(15 * time.Millisecond)
	pKeybdEvent.Call(uintptr(vk), 0, 2 /* KEYEVENTF_KEYUP */, 0)
	return true
}

func (w *win) LockScreen() error {
	if r, _, err := pLockWorkStation.Call(); r == 0 {
		return err
	}
	return nil
}

func hidden(name string, args ...string) error {
	c := exec.Command(name, args...)
	c.SysProcAttr = &syscall.SysProcAttr{HideWindow: true}
	return c.Run()
}

func (w *win) Power(op string) error {
	switch op {
	case "sleep":
		return hidden("rundll32.exe", "powrprof.dll,SetSuspendState", "0,1,0")
	case "restart":
		return hidden("shutdown.exe", "/r", "/t", "0")
	case "shutdown":
		return hidden("shutdown.exe", "/s", "/t", "0")
	}
	return errors.New("orden desconocida")
}

// KeepAwake mantiene el equipo despierto mientras esté activo. SetThreadExecutionState vale por hilo: por eso
// un hilo propio fijo del sistema operativo.
func (w *win) KeepAwake(on bool) { w.awake <- on }

func (w *win) keepAwakeLoop() {
	runtime.LockOSThread()
	const continuous, system = 0x80000000, 0x00000001
	for on := range w.awake {
		if on {
			pSetThreadExecutionState.Call(uintptr(continuous | system))
		} else {
			pSetThreadExecutionState.Call(uintptr(continuous))
		}
	}
}

func (w *win) Name() string { h, _ := os.Hostname(); return h }
