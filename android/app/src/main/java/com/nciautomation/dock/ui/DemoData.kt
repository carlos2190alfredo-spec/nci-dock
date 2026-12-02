package com.nciautomation.dock.ui

import com.nciautomation.dock.net.Agenda
import com.nciautomation.dock.net.AgendaEvent
import com.nciautomation.dock.net.AgentSession
import com.nciautomation.dock.net.ControlState
import com.nciautomation.dock.net.DayStats
import com.nciautomation.dock.net.DockAction
import com.nciautomation.dock.net.LaunchableApp
import com.nciautomation.dock.net.MacNotice
import com.nciautomation.dock.net.NowPlaying
import com.nciautomation.dock.net.ProviderUsage
import com.nciautomation.dock.net.UsageWindow
import com.nciautomation.dock.net.ProjectStat
import com.nciautomation.dock.net.QuestionOption
import com.nciautomation.dock.net.QuestionSpec
import com.nciautomation.dock.net.RemoteState
import com.nciautomation.dock.net.RunningApp
import com.nciautomation.dock.net.SystemInfo
import com.nciautomation.dock.net.DockSnapshot
import com.nciautomation.dock.net.DockTimer
import com.nciautomation.dock.net.MacMetrics
import com.nciautomation.dock.net.MediaState
import com.nciautomation.dock.net.OpenTarget
import com.nciautomation.dock.net.PendingRequest

/**
 * SOLO DEMOSTRACIÓN (compilación de depuración, `--ez demo true`). La pantalla muestra la etiqueta
 * «DEMOSTRACIÓN · datos de ejemplo» y no envía nada al Mac. La app normal arranca vacía o con datos reales.
 */
object DemoData {
    val installed get() = (apps.map { LaunchableApp(it.key, it.name, true) } + listOf("Netflix", "Spotify", "Photoshop", "Excel", "Zoom", "Slack").map { LaunchableApp("demo.x.$it", it) })

    val apps = listOf("Claude", "ChatGPT", "Visual Studio Code", "Safari", "Terminal", "Figma", "Finder", "Mail", "Notas", "Música", "Vista Previa", "Calendario")
        .mapIndexed { i, n -> RunningApp(100 + i, "demo.$i", n, i == 0, i == 7, i == 9, n != "Finder") }

    fun snapshot(): DockSnapshot {
        val t = System.currentTimeMillis() / 1000.0
        return DockSnapshot(
            seq = 1, serverTime = t, macName = "MacBook Pro (demo)", macState = "awake",
            agents = listOf(
                AgentSession("codex:a", "codex", "a", "nci-site", state = "permission", lastActivity = t - 40, detail = "Usando shell", surface = "desktop"),
                AgentSession("claude:b", "claude", "b", "web-tienda", state = "permission", lastActivity = t - 12, detail = "Usando Bash", surface = "vscode"),
                AgentSession("claude:c", "claude", "c", "vizion-tattoo", state = "working", lastActivity = t - 3, detail = "Usando Edit", surface = "desktop", effort = "high"),
            ),
            requests = listOf(
                PendingRequest("codex:a#1", "codex", "codex:a", "a", "nci-site", "~/Downloads/nci-site", "permission", "Ejecutar comando", "shell",
                    "npm run build", "Comando:\nnpm run build", t - 40, "pending", false, OpenTarget("app", "Abrir Codex")),
                PendingRequest("claude:q#3", "claude", "claude:c", "c", "vizion-tattoo", "~/vizion", "question", "Pregunta", "AskUserQuestion",
                    "¿Qué versión publico?", "", t - 5, "pending", true, OpenTarget("app", "Abrir Claude"),
                    questions = listOf(QuestionSpec("¿Qué versión del hero quieres publicar?", "Versión", false, listOf(
                        QuestionOption("V18 con cortometraje", "La actual, con vídeo en la portada"), QuestionOption("V17 estática", "Sin vídeo, carga más rápido"))))),
                PendingRequest("claude:b#2", "claude", "claude:b", "b", "web-tienda", "~/web-tienda", "permission", "Ejecutar comando", "Bash",
                    "git push origin main", "Comando:\ngit push origin main\n\nDescripción: Publicar la rama principal", t - 12, "pending", true, OpenTarget("app", "Abrir VS Code")),
            ),
            metrics = MacMetrics(t - 2, 76, true, true, 23.0, "normal", 61.0, uptimeSec = 273_600.0),
            media = MediaState("Música", true, "Canción de ejemplo", "Artista de ejemplo", true, t),
            timers = listOf(DockTimer("x", "Enfoque", 1500.0, "running", t + 1104, 1104.0, "dock", "siri", t, phase = "focus", cycle = 2, cycles = 4)),
            system = SystemInfo(
                cores = listOf(62.0, 18.0, 44.0, 12.0, 30.0, 9.0, 22.0, 7.0, 51.0, 15.0, 26.0, 8.0),
                cpuHistory = listOf(18, 22, 19, 31, 28, 44, 39, 26, 23, 21, 35, 52, 41, 30, 24, 27, 23).map { it.toDouble() },
                netHistory = listOf(4, 6, 5, 9, 22, 31, 18, 12, 8, 7, 14, 40, 26, 15, 11, 9, 12).map { it * 1_000_000.0 },
                netDownBps = 12_400_000.0, netUpBps = 1_100_000.0, diskFreeGB = 212.0, diskTotalGB = 500.0,
                memAppGB = 6.4, memWiredGB = 2.6, memCompressedGB = 0.8, memTotalGB = 16.0, batteryHealthPercent = 87, batteryCycles = 342,
            ),
            controls = ControlState(volume = 54, outputMuted = false, micMuted = false, mediaKeysAllowed = true),
            actions = listOf(DockAction("mic", "mic", "Micrófono", false), DockAction("mute", "mute", "Silenciar Mac", false), DockAction("lock", "lock", "Bloquear pantalla"),
                DockAction("a", "app", "Terminal"), DockAction("b", "app", "Figma"), DockAction("c", "shortcut", "Modo reunión")),
            nowPlaying = NowPlaying("Google Chrome", "Video de ejemplo - YouTube", true), skips = listOf(com.nciautomation.dock.net.SkipAction("ad", "Saltar anuncio")), keepAwake = true, allowBypass = false,
            usage = listOf(
                ProviderUsage("claude", listOf(UsageWindow("5 horas", 42.0, t + 7400), UsageWindow("Semanal", 73.0, t + 400_000)), t - 20),
                ProviderUsage("codex", listOf(UsageWindow("5 horas", 17.0, t + 3000), UsageWindow("Semanal", 11.0, t + 500_000)), t - 20)),
            remote = RemoteState(true, t + 600, true), noticesStatus = "on",
            notices = listOf(MacNotice("1", "Mail", "Correo de ejemplo", "Texto de ejemplo", t - 60), MacNotice("2", "Calendario", "Reunión de ejemplo", "En 10 minutos", t - 300)),
            agenda = Agenda("connected", AgendaEvent("Reunión de ejemplo", "Trabajo", t + 25 * 60, t + 55 * 60)),
            stats = (24..30).map { d ->
                DayStats("2026-11-$d", approved = 6, denied = 1, elsewhere = 3, focusMinutes = 75.0, focusSessions = 3,
                    projects = listOf(ProjectStat("nci-site", "codex", 900.0 + (d % 5) * 1300, 420.0), ProjectStat("web-tienda", "claude", 2100.0 + (d % 3) * 700, 260.0),
                        ProjectStat("vizion-tattoo", "claude", 800.0, 90.0)))
            },
        )
    }
}
