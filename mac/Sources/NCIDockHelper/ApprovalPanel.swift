import AppKit
import DockCore

/// Ventana flotante del Mac para decidir permisos y responder preguntas.
/// No roba el foco ni tiene botón por defecto: pulsar Intro mientras escribes nunca aprueba nada.
final class ApprovalPanel: NSObject, NSWindowDelegate {
    static let shared = ApprovalPanel()
    private var panel: NSPanel?
    private var currentId: String?
    private var snoozed = Set<String>()
    private var optionButtons: [[NSButton]] = []
    private var freeFields: [NSTextField] = []
    private var approveButtons: [NSButton] = []
    private var shownAt = 0.0

    func update() {
        let open = DockStore.shared.requests.values.filter { $0.status == .pending && $0.canDecideFromDock }.sorted { $0.createdAt < $1.createdAt }
        snoozed.formIntersection(open.map { $0.id })
        guard Prefs.macWindow, let next = open.first(where: { !snoozed.contains($0.id) }) else { hide(); return }
        if next.id == currentId, panel?.isVisible == true { return }
        if let currentId, open.contains(where: { $0.id == currentId && !snoozed.contains($0.id) }) { return } // no cambiar bajo el cursor
        show(next, more: open.count - 1)
    }

    private func hide() { currentId = nil; panel?.orderOut(nil) }

    private func label(_ s: String, size: CGFloat, weight: NSFont.Weight = .regular, color: NSColor = .labelColor, width: CGFloat = 440) -> NSTextField {
        let l = NSTextField(wrappingLabelWithString: s)
        l.font = .systemFont(ofSize: size, weight: weight); l.textColor = color
        l.preferredMaxLayoutWidth = width
        return l
    }

    private func show(_ r: PendingRequest, more: Int) {
        currentId = r.id
        shownAt = now()
        optionButtons = []; freeFields = []; approveButtons = []
        let agent = r.agent == .claude ? "Claude" : "Codex"
        var views: [NSView] = [
            label("\(agent) · \(r.kind == .question ? tr("Pregunta") : tr("Permiso solicitado"))" + (more > 0 ? "   " + tr("(+{0} en espera)", more) : ""), size: 12, weight: .semibold, color: .systemOrange),
            label(r.project, size: 20, weight: .bold),
        ]
        if r.kind == .question, let qs = r.questions {
            for (qi, q) in qs.enumerated() {
                views.append(label(q.question, size: 13, weight: .semibold))
                var buttons: [NSButton] = []
                for o in q.options {
                    let title = o.description.isEmpty ? o.label : "\(o.label) — \(o.description)"
                    let b = q.multiSelect ? NSButton(checkboxWithTitle: title.truncated(110), target: nil, action: nil)
                                          : NSButton(radioButtonWithTitle: title.truncated(110), target: self, action: #selector(radio(_:)))
                    b.tag = qi
                    b.toolTip = title
                    buttons.append(b); views.append(b)
                }
                optionButtons.append(buttons)
                let f = NSTextField(string: "")
                f.placeholderString = tr("Otra respuesta (opcional)")
                f.widthAnchor.constraint(equalToConstant: 440).isActive = true
                freeFields.append(f); views.append(f)
            }
        } else {
            let local = AgentHub.shared.macText[r.id]
            views.append(label(local?.title ?? r.title, size: 13, color: .secondaryLabelColor))
            let text = NSTextView(frame: NSRect(x: 0, y: 0, width: 440, height: 130))
            let full = local?.full ?? r.fullAction
            text.string = full.isEmpty ? r.summary : full
            text.isEditable = false
            text.font = .monospacedSystemFont(ofSize: 12, weight: .regular)
            text.autoresizingMask = [.width]
            let scroll = NSScrollView()
            scroll.documentView = text; scroll.hasVerticalScroller = true; scroll.borderType = .lineBorder
            scroll.widthAnchor.constraint(equalToConstant: 440).isActive = true
            scroll.heightAnchor.constraint(equalToConstant: 130).isActive = true
            views.append(scroll)
        }
        let later = NSButton(title: tr("Más tarde"), target: self, action: #selector(snooze))
        let app = NSButton(title: tr("Decidir en {0}", agent), target: self, action: #selector(inApp))
        var row: [NSView] = [later, app]
        if r.kind == .question {
            let send = NSButton(title: tr("Enviar respuesta"), target: self, action: #selector(sendAnswers))
            send.bezelColor = .systemBlue; row.append(send); approveButtons.append(send)
        } else {
            let deny = NSButton(title: tr("Rechazar"), target: self, action: #selector(deny))
            deny.contentTintColor = .systemRed
            let ok = NSButton(title: tr("Aprobar"), target: self, action: #selector(approve))
            ok.bezelColor = .systemBlue
            row.append(deny); row.append(ok); approveButtons.append(ok)
        }
        let buttons = NSStackView(views: row); buttons.orientation = .horizontal; buttons.spacing = 8
        views.append(buttons)

        let stack = NSStackView(views: views)
        stack.orientation = .vertical; stack.alignment = .leading; stack.spacing = 8
        stack.edgeInsets = NSEdgeInsets(top: 14, left: 18, bottom: 16, right: 18)
        stack.translatesAutoresizingMaskIntoConstraints = false

        let p = panel ?? {
            let p = NSPanel(contentRect: NSRect(x: 0, y: 0, width: 476, height: 300), styleMask: [.titled, .closable, .nonactivatingPanel, .utilityWindow], backing: .buffered, defer: false)
            p.title = "NCI Dock"
            p.level = .floating
            p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
            p.isReleasedWhenClosed = false
            p.hidesOnDeactivate = false
            p.becomesKeyOnlyIfNeeded = true
            p.delegate = self
            return p
        }()
        panel = p
        let wasVisible = p.isVisible
        let host = NSView()
        host.addSubview(stack)
        NSLayoutConstraint.activate([stack.leadingAnchor.constraint(equalTo: host.leadingAnchor), stack.trailingAnchor.constraint(equalTo: host.trailingAnchor),
                                     stack.topAnchor.constraint(equalTo: host.topAnchor), stack.bottomAnchor.constraint(equalTo: host.bottomAnchor)])
        p.contentView = host
        p.setContentSize(NSSize(width: 476, height: stack.fittingSize.height))
        if !wasVisible, let screen = NSScreen.main {
            let f = screen.visibleFrame
            p.setFrameTopLeftPoint(NSPoint(x: f.maxX - p.frame.width - 14, y: f.maxY - 14))
        }
        p.orderFrontRegardless()
    }

    @objc private func radio(_ sender: NSButton) {
        for b in optionButtons[sender.tag] where b !== sender { b.state = .off }
    }

    /// Evita aprobar con un clic que ya iba en camino cuando la ventana apareció o cambió.
    private var settled: Bool { now() - shownAt > 0.6 }

    @objc private func approve() { guard settled, let id = currentId else { return }; _ = AgentHub.shared.decide(requestId: id, allow: true); advance() }
    @objc private func deny() { guard settled, let id = currentId else { return }; _ = AgentHub.shared.decide(requestId: id, allow: false); advance() }
    @objc private func snooze() { if let id = currentId { snoozed.insert(id) }; advance() }
    @objc private func inApp() {
        guard let id = currentId, let r = DockStore.shared.request(id) else { return }
        AgentHub.shared.release(requestId: id)
        _ = OpenRouter.open(r, surface: DockStore.shared.agent(r.sessionKey)?.surface)
        advance()
    }
    @objc private func sendAnswers() {
        guard settled, let id = currentId, let qs = DockStore.shared.request(id)?.questions, qs.count == optionButtons.count else { return }
        var answers: [String] = []
        for (i, q) in qs.enumerated() {
            let free = freeFields[i].stringValue.trimmingCharacters(in: .whitespacesAndNewlines)
            let chosen = optionButtons[i].enumerated().filter { $0.element.state == .on }.map { q.options[$0.offset].label }
            let value = free.isEmpty ? chosen.joined(separator: ", ") : (q.multiSelect && !chosen.isEmpty ? (chosen + [free]).joined(separator: ", ") : free)
            if value.isEmpty { NSSound.beep(); return }
            answers.append(value)
        }
        _ = AgentHub.shared.answer(requestId: id, answers: answers)
        advance()
    }

    private func advance() { currentId = nil; update() }

    func windowShouldClose(_ sender: NSWindow) -> Bool { snooze(); return false }
}
