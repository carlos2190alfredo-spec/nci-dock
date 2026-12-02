package main

import (
	"ncidock/internal/app"
	"ncidock/internal/hookipc"
)

func startHooks(a *app.App, dir string, logf func(string, ...any)) {
	if _, err := hookipc.Start(a.Hub, dir); err != nil {
		logf("no se pudo abrir el puerto de los hooks: %v", err)
	}
}
