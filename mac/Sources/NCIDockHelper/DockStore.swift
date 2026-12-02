import Foundation
import DockCore

/// Estado único del tablero. Se usa solo desde la cola principal.
final class DockStore {
    static let shared = DockStore()

    private(set) var agents: [String: AgentSession] = [:]
    private(set) var requests: [String: PendingRequest] = [:]
    var metrics: MacMetrics?
    var media: MediaState?
    var macState = "awake"
    private(set) var seq = 0

    /// Se invoca (con rebote de 250 ms) cuando cambia algo visible.
    var onChange: (() -> Void)?
    private var pendingNotify = false

    func changed() {
        seq += 1
        guard !pendingNotify else { return }
        pendingNotify = true
        // Rebote corto: agrupa ráfagas de hooks sin que se note el retraso.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.1) { [weak self] in
            self?.pendingNotify = false
            self?.onChange?()
        }
    }

    func forgetTurnStarts(_ agent: AgentKind) {
        for (k, v) in agents where v.agent == agent && v.state == .working { agents[k]?.turnStartedAt = nil }
    }

    /// Sesiones quitadas del panel a mano. Vuelven solas si tienen actividad nueva.
    private(set) var dismissed: Set<String> = []

    /// Devuelve el motivo si no se puede quitar.
    func dismissAgent(_ key: String) -> String? {
        guard let s = agents[key] else { _ = CodexActivity.shared.dismiss(key); return nil }
        let pending = pendingRequests(session: key)
        guard Dismissal.allowed(state: s.state, pendingKinds: pending.map { $0.kind }) else {
            return trd("Esa sesión está trabajando o espera una decisión")
        }
        for r in pending { requests.removeValue(forKey: r.id) }
        agents.removeValue(forKey: key)
        dismissed.insert(key)
        changed()
        return nil
    }

    func upsertAgent(_ s: AgentSession) {
        dismissed.remove(s.key)
        if let old = agents[s.key] { StatsService.shared.observe(previous: old, at: s.lastActivity) }
        agents[s.key] = s; changed()
    }
    func agent(_ key: String) -> AgentSession? { agents[key] }

    func putRequest(_ r: PendingRequest) { requests[r.id] = r; changed() }
    func request(_ id: String) -> PendingRequest? { requests[id] }

    func setRequestStatus(_ id: String, _ st: RequestStatus, via: String = "app") {
        guard var r = requests[id] else { return }
        if r.status == .pending && st != .pending {
            let outcome: String = {
                switch st {
                case .allowed: return r.kind == .question ? "answered" : "allowed"
                case .denied: return "denied"
                case .expired: return "expired"
                default: return "elsewhere"
                }
            }()
            DecisionHistory.shared.add(r, outcome: outcome, via: via)
        }
        if r.status == .pending && r.kind == .permission && r.toolName != "AskUserQuestion" {
            switch st {
            case .allowed: StatsService.shared.decision(allowed: true)
            case .denied: StatsService.shared.decision(allowed: false)
            case .resolvedElsewhere: StatsService.shared.resolvedElsewhere()
            default: break
            }
        }
        r.status = st
        r.canDecideFromDock = false
        requests[id] = r
        changed()
        // Las solicitudes cerradas se muestran unos segundos como confirmación y luego desaparecen.
        DispatchQueue.main.asyncAfter(deadline: .now() + 8) { [weak self] in
            guard let self, let cur = self.requests[id], cur.status != .pending else { return }
            self.requests.removeValue(forKey: id)
            self.changed()
        }
    }

    func markNotDecidable(_ id: String, why: String = "closed") {
        guard var r = requests[id], r.canDecideFromDock else { return }
        r.canDecideFromDock = false
        r.why = why
        requests[id] = r
        changed()
        // La sesión dejó de esperar (la respondieron en la app, se canceló o se cortó la espera): la tarjeta ya no se puede
        // decidir aquí, así que se retira sola a los 2 minutos si nada la resolvió antes.
        if why == "closed" {
            DispatchQueue.main.asyncAfter(deadline: .now() + 120) { [weak self] in
                guard let self, let cur = self.requests[id], cur.status == .pending, cur.why == "closed" else { return }
                Log.info("request closed card retired")
                self.setRequestStatus(id, .resolvedElsewhere)
            }
        }
    }

    /// Quita una tarjeta duplicada sin dejar rastro en el historial (la misma solicitud llegó por dos vías).
    func dropRequest(_ id: String) {
        guard requests.removeValue(forKey: id) != nil else { return }
        changed()
    }

    func pendingRequests(session key: String) -> [PendingRequest] {
        requests.values.filter { $0.sessionKey == key && $0.status == .pending }
    }

    /// Caducidad: sin eventos durante un tiempo, el estado deja de presentarse como vigente.
    func sweep() {
        let t = now()
        var dirty = false
        for (k, var s) in agents {
            let age = t - s.lastActivity
            if age > 12 * 3600 { agents.removeValue(forKey: k); dirty = true; continue }
            if s.state == .working && age > 15 * 60 {
                s.state = .unknown; s.detail = trd("Sin eventos recientes"); s.turnStartedAt = nil; agents[k] = s; dirty = true
            } else if (s.state == .finished || s.state == .waitingInput) && age > 3 * 3600 {
                s.state = .unknown; agents[k] = s; dirty = true
            }
        }
        for (id, r) in requests where r.status == .pending && t - r.createdAt > 6 * 3600 {
            DecisionHistory.shared.add(r, outcome: "expired", via: "app")
            requests[id]?.status = .expired; dirty = true
            DispatchQueue.main.asyncAfter(deadline: .now() + 8) { [weak self] in self?.requests.removeValue(forKey: id); self?.changed() }
        }
        if dirty { changed() }
    }

    func snapshot() -> DockSnapshot {
        let reqs = requests.values.sorted { $0.createdAt < $1.createdAt }
        let all = Array(agents.values) + CodexActivity.shared.sessions(hooked: Set(agents.keys))
        let ags = all.sorted {
            if rank($0.state) != rank($1.state) { return rank($0.state) < rank($1.state) }
            return $0.lastActivity > $1.lastActivity
        }
        var snap = DockSnapshot(seq: seq, serverTime: now(), macName: Host.current().localizedName ?? "Mac",
                                macState: macState, agents: ags, requests: reqs, metrics: metrics, media: media,
                                timers: TimerService.shared.timers, integrations: Integrations.current())
        snap.system = SystemSampler.shared.info
        snap.controls = Controls.state
        snap.actions = ActionBoard.shared.published()
        snap.agenda = CalendarService.shared.agenda
        snap.stats = StatsService.shared.published()
        snap.remote = RemoteControl.shared.state
        snap.notices = MacNotices.shared.items
        snap.noticesStatus = MacNotices.shared.status
        snap.nowPlaying = AudioNow.current
        snap.usage = UsageService.shared.published
        snap.keepAwake = KeepAwake.shared.active
        snap.lowPower = LowPower.active
        snap.trustUntil = DeviceRegistry.shared.current?.trustedUntil
        snap.skips = BrowserSkip.shared.available
        snap.allowBypass = Prefs.allowBypass
        snap.context = ContextControls.shared.state
        snap.helperVersion = Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String
        return snap
    }

    private func rank(_ s: AgentState) -> Int {
        switch s {
        case .permission: return 0
        case .waitingInput: return 1
        case .working: return 2
        case .recent: return 3
        case .finished: return 4
        case .unknown: return 5
        case .disconnected: return 6
        }
    }
}
