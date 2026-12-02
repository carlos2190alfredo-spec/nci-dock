import Foundation
import AppKit
import IOKit.pwr_mgt
import ApplicationServices
import DockCore

/// Controles de la sesión abierta en la app de Claude o Codex, usando sus atajos y comandos documentados.
/// Actúan sobre la sesión que esté ABIERTA en la app: no existe una API para elegirla desde fuera.
final class SessionControl {
    static let shared = SessionControl()
    /// Un menú abierto desde el dock admite números/flechas durante este tiempo.
    private var menuUntil = 0.0
    private var menuAgent: AgentKind = .claude

    private static func bundle(_ a: AgentKind) -> String { a == .claude ? "com.anthropic.claudefordesktop" : "com.openai.codex" }

    private func bring(_ agent: AgentKind, then: @escaping (Bool) -> Void) {
        let id = Self.bundle(agent)
        guard let url = NSWorkspace.shared.urlForApplication(withBundleIdentifier: id) else { return then(false) }
        let wasFront = NSWorkspace.shared.frontmostApplication?.bundleIdentifier == id
        NSWorkspace.shared.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration()) { _, _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + (wasFront ? 0.08 : 0.55)) {
                then(NSWorkspace.shared.frontmostApplication?.bundleIdentifier == id)
            }
        }
    }

    private func typeAndSubmit(_ text: String) {
        for ch in text {
            var u = Array(String(ch).utf16)
            for down in [true, false] {
                let e = CGEvent(keyboardEventSource: nil, virtualKey: 0, keyDown: down)
                e?.flags = []
                e?.keyboardSetUnicodeString(stringLength: u.count, unicodeString: &u)
                e?.post(tap: .cghidEventTap)
            }
            usleep(4_000)
        }
        usleep(250_000)
        Controls.tap(36, flags: [])
    }

    private static let digits: [String: CGKeyCode] = ["1": 18, "2": 19, "3": 20, "4": 21, "5": 23, "6": 22, "7": 26, "8": 28, "9": 25]
    private static let menuKeys: [String: CGKeyCode] = ["up": 126, "down": 125, "enter": 36, "escape": 53]

    /// Esc detiene la respuesta en curso, pero con un permiso o pregunta abiertos los cancelaría.
    private func interruptBlocker(_ agent: AgentKind) -> String? {
        let name = agent == .claude ? "Claude" : "Codex"
        if Controls.screenIsLocked { return trd("El Mac está bloqueado") }
        if DockStore.shared.requests.values.contains(where: { $0.agent == agent && $0.status == .pending && $0.kind != .idle }) {
            return trd("{0} está esperando una decisión: respóndela antes de detener", name)
        }
        if !DockStore.shared.agents.values.contains(where: { $0.agent == agent && $0.state == .working && ($0.surface == nil || $0.surface == "desktop") }) {
            return trd("{0} no tiene una sesión trabajando en la app de escritorio", name)
        }
        return nil
    }

    /// Con un permiso o pregunta abiertos, un Intro de más podría aceptarlos.
    private func compactBlocker(_ agent: AgentKind) -> String? {
        if Controls.screenIsLocked { return trd("El Mac está bloqueado") }
        if DockStore.shared.requests.values.contains(where: { $0.agent == agent && $0.status == .pending && $0.kind != .idle }) {
            return trd("{0} está esperando una decisión: respóndela antes de compactar", agent == .claude ? "Claude" : "Codex")
        }
        return nil
    }

    /// El primer Intro puede limitarse a elegir /compact en la lista de comandos y dejarlo escrito:
    /// el segundo lo envía. Si ya se había enviado, cae sobre el cuadro vacío y no hace nada.
    private func compact(_ agent: AgentKind, done: @escaping (Bool, String) -> Void) {
        let name = agent == .claude ? "Claude" : "Codex"
        if let why = compactBlocker(agent) { return done(false, why) }
        bring(agent) { ok in
            guard ok else { return done(false, trd("No pude traer {0} al frente", name)) }
            if let why = self.compactBlocker(agent) { return done(false, why) }
            Log.info("session op=compact agent=\(agent.rawValue)")
            self.typeAndSubmit("/compact")
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) {
                guard self.compactBlocker(agent) == nil,
                      NSWorkspace.shared.frontmostApplication?.bundleIdentifier == Self.bundle(agent) else {
                    return done(false, trd("/compact quedó escrito en {0} sin confirmar el envío. Revísalo en el Mac.", name))
                }
                Controls.tap(36, flags: [])
                done(true, trd("Compactar enviado a {0}", name))
            }
        }
    }

    /// Lista cerrada de operaciones.
    func perform(agent: AgentKind, op: String, done: @escaping (Bool, String) -> Void) {
        let name = agent == .claude ? "Claude" : "Codex"
        guard AXIsProcessTrusted() else { return done(false, trd("Falta Accesibilidad en el Mac")) }
        guard !Controls.screenIsLocked else { return done(false, trd("El Mac está bloqueado")) }

        if op == "interrupt" {
            if let why = interruptBlocker(agent) { return done(false, why) }
            return bring(agent) { ok in
                guard ok else { return done(false, trd("No pude traer {0} al frente", name)) }
                // Traer la app tarda: pudo llegar un permiso mientras tanto y Esc lo cancelaría.
                if let why = self.interruptBlocker(agent) { return done(false, why) }
                Log.info("session op=interrupt agent=\(agent.rawValue)")
                Controls.tap(53, flags: [])
                // No se sabe qué sesión se detuvo: se descarta el reloj para no avisar luego de un turno inventado.
                DockStore.shared.forgetTurnStarts(agent)
                done(true, trd("Se envió Detener a la conversación abierta en {0}. Compruébalo en el Mac.", name))
            }
        }

        if op == "compact" { return compact(agent, done: done) }

        if let code = Self.digits[op] ?? Self.menuKeys[op] {
            guard now() < menuUntil, menuAgent == agent,
                  NSWorkspace.shared.frontmostApplication?.bundleIdentifier == Self.bundle(agent) else { return done(false, trd("Abre primero el menú desde el dock")) }
            Controls.tap(code, flags: [])
            menuUntil = op == "enter" || op == "escape" || Self.digits[op] != nil ? 0 : now() + 20
            return done(true, "")
        }

        // Atajos documentados. Claude: ⌘⇧I modelo, ⌘⇧E esfuerzo, ⌘⇧M modo. Codex: ⌃⇧M modelo.
        let action: (() -> Void)
        let message: String
        var opensMenu = false
        switch (agent, op) {
        case (.claude, "model"): action = { Controls.tap(34, flags: [.maskCommand, .maskShift]) }; message = trd("Menú de modelo abierto en Claude"); opensMenu = true
        case (.claude, "effort"): action = { Controls.tap(14, flags: [.maskCommand, .maskShift]) }; message = trd("Menú de esfuerzo abierto en Claude"); opensMenu = true
        case (.claude, "mode"):
            // El menú de modos de Claude incluye «omitir permisos»: exige la misma autorización en el Mac.
            guard Prefs.allowBypass else { return done(false, trd("Habilita en el Mac «Cambiar modo desde el dock (incluye omitir permisos)»")) }
            action = { Controls.tap(46, flags: [.maskCommand, .maskShift]) }; message = trd("Menú de modos abierto en Claude"); opensMenu = true
        case (.codex, "model"): action = { Controls.tap(46, flags: [.maskControl, .maskShift]) }; message = trd("Menú de modelos abierto en Codex"); opensMenu = true
        case (.codex, "effort"): action = { self.typeAndSubmit("/reasoning") }; message = trd("Menú de razonamiento en Codex"); opensMenu = true
        case (.claude, "remote-control"): action = { self.typeAndSubmit("/remote-control") }; message = trd("Control remoto de la sesión solicitado a Claude")
        default: return done(false, trd("Esa función no existe en {0}", name))
        }
        bring(agent) { ok in
            guard ok else { return done(false, trd("No pude traer {0} al frente", name)) }
            Log.info("session op=\(op) agent=\(agent.rawValue)")
            action()
            if opensMenu { self.menuUntil = now() + 25; self.menuAgent = agent }
            done(true, message)
        }
    }
}

/// Mantiene el Mac despierto mientras esté activado (aserción de energía pública). Cerrar la tapa sigue suspendiendo.
final class KeepAwake {
    static let shared = KeepAwake()
    private var id: IOPMAssertionID = 0
    private(set) var active = false

    func apply() { set(Prefs.keepAwake) }

    func set(_ on: Bool) {
        Prefs.keepAwake = on
        if on && !active {
            let r = IOPMAssertionCreateWithName(kIOPMAssertionTypePreventUserIdleDisplaySleep as CFString, IOPMAssertionLevel(kIOPMAssertionLevelOn),
                                                "NCI Dock: mantener el Mac despierto" as CFString, &id)
            active = r == kIOReturnSuccess
        } else if !on && active {
            IOPMAssertionRelease(id); active = false
        }
        Log.info("keep awake=\(active)")
        DockStore.shared.changed()
    }
}
