import Foundation
import CryptoKit
import SQLite3
import DockCore

// Autoprueba del núcleo (sin XCTest). Termina con código 1 si algo falla.
var failures = 0
func check(_ c: Bool, _ name: String) { print(c ? "PASS \(name)" : "FAIL \(name)"); if !c { failures += 1 } }

// Base32 ida y vuelta + tolerancia a guiones, minúsculas, 0/1.
let tok = Data([0x01, 0x23, 0x45, 0x67, 0x89, 0xab, 0xcd, 0xef, 0x10, 0x32])
let b = Base32.encode(tok)
check(b.count == 16, "base32 length 16")
check(Base32.decode(Base32.grouped(b).lowercased()) == tok, "base32 roundtrip grouped/lowercase")

// Emparejamiento completo entre dos partes simuladas.
let mac = P256.KeyAgreement.PrivateKey(), dev = P256.KeyAgreement.PrivateKey()
let nc = DockCrypto.randomBytes(16), ns = DockCrypto.randomBytes(16)
let s1 = try DockCrypto.ecdh(privateKey: mac, peerX963: dev.publicKey.x963Representation)
let s2 = try DockCrypto.ecdh(privateKey: dev, peerX963: mac.publicKey.x963Representation)
check(s1 == s2, "ecdh shared secret agrees")
let k1 = DockCrypto.pairingKey(shared: s1, token: tok, nc: nc, ns: ns)
let kBad = DockCrypto.pairingKey(shared: s2, token: Data(repeating: 0, count: 10), nc: nc, ns: ns)
let cm = DockCrypto.hmac(key: k1, Data("client".utf8), dev.publicKey.x963Representation, mac.publicKey.x963Representation)
let cmBad = DockCrypto.hmac(key: kBad, Data("client".utf8), dev.publicKey.x963Representation, mac.publicKey.x963Representation)
check(!DockCrypto.constantTimeEqual(cm, cmBad), "wrong token yields different confirmation")

// Sesión cifrada, anti-repetición y manipulación.
let dk = DockCrypto.deviceKey(pairingKey: k1)
let keys = DockCrypto.sessionKeys(deviceKey: dk, nc: nc, ns: ns)
let sealer = FrameSealer(key: keys.c2s), opener = FrameOpener(key: keys.c2s)
let f1 = try sealer.seal(Data("hola".utf8)), f2 = try sealer.seal(Data("dos".utf8))
check((try? opener.open(f1)) == Data("hola".utf8), "frame 1 decrypts")
check((try? opener.open(f1)) == nil, "replayed frame rejected")
var tampered = f2; tampered[tampered.count - 1] ^= 0xff
check((try? opener.open(tampered)) == nil, "tampered frame rejected")
check((try? opener.open(f2)) == Data("dos".utf8), "frame 2 decrypts after rejected tamper")
check((try? FrameOpener(key: keys.s2c).open(f2)) == nil, "direction keys differ")

// Vector fijo para la prueba cruzada con Kotlin (android/app/src/test/.../DockCryptoTest.kt).
let fixedIkm = Data(repeating: 0x0b, count: 22), fixedSalt = Data((0...12).map { UInt8($0) })
let okm = DockCrypto.hkdf(ikm: fixedIkm, salt: fixedSalt, info: Data((0xf0...0xf9).map { UInt8($0) }), length: 42)
check(okm.map { String(format: "%02x", $0) }.joined() ==
      "3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", "HKDF RFC5869 case 1")
let vkeys = DockCrypto.sessionKeys(deviceKey: Data(repeating: 7, count: 32), nc: Data(repeating: 1, count: 16), ns: Data(repeating: 2, count: 16))
print("VECTOR c2s=\(vkeys.c2s.map { String(format: "%02x", $0) }.joined())")
let vs = FrameSealer(key: vkeys.c2s)
print("VECTOR frame1(\"ping\")=\(try vs.seal(Data("ping".utf8)).base64EncodedString())")

// Filtro de hooks: excluye conversación y respuestas.
let filtered = HookIPC.filter(["session_id": "s", "prompt": "secreto", "transcript_path": "/x", "tool_input": ["command": String(repeating: "a", count: 5000)]])
check(filtered["prompt"] == nil && filtered["transcript_path"] == nil, "hook filter drops prompt/transcript")
check(((filtered["tool_input"] as? [String: Any])?["command"] as? String)?.count ?? 0 <= 4001, "hook filter clips long strings")

// Regresión: una pregunta real de AskUserQuestion debe llegar completa tras el filtro del hook.
let askRaw = """
{"hook_event_name":"PermissionRequest","tool_name":"AskUserQuestion","session_id":"s","tool_input":{"questions":[
 {"question":"¿Cuál?","header":"H","multiSelect":false,"options":[{"label":"Uno","description":"primera"},{"label":"Dos","description":"segunda","preview":"x"}]}]}}
"""
let ask = try JSONSerialization.jsonObject(with: Data(askRaw.utf8)) as! [String: Any]
check(!HookIPC.isClipped(ask["tool_input"]!), "AskUserQuestion is not flagged as truncated")
let forwarded = try JSONSerialization.data(withJSONObject: HookIPC.filter(ask))
let back = try JSONSerialization.jsonObject(with: forwarded) as! [String: Any]
let specs = QuestionSpec.parse(back["tool_input"])
check(specs?.first?.options.map { $0.label } == ["Uno", "Dos"], "AskUserQuestion options survive the hook filter")
check(specs?.first?.question == "¿Cuál?", "AskUserQuestion question text survives")
check(HookIPC.isClipped(["command": String(repeating: "a", count: 4001)]), "oversized command is flagged as truncated")
check(!HookIPC.isClipped(["command": String(repeating: "a", count: 4000)]), "4000-char command is complete")
check(QuestionSpec.validAnswers(["Uno"], count: 1) && !QuestionSpec.validAnswers([" "], count: 1) && !QuestionSpec.validAnswers(["a", "b"], count: 1), "answer validation")

// Límites de uso: texto real de /usage (Claude Code 2.1.330) y respuesta de Codex.
let usageText = """
You are currently using your subscription to power your Claude Code usage

Current session: 5% used · resets Dec 1 at 3:49am (America/Panama)
Current week (all models): 23% used · resets Dec 5 at 11:59pm (America/Panama)
Current week (Fable): 0% used · resets Dec 6 at 12am (America/Panama)

  94%  Start fresh when you switch tasks
"""
let ref = ISO8601DateFormatter().date(from: "2026-11-30T23:00:00-05:00")!
let uw = UsageParser.claude(usageText, now: ref)
check(uw.map { $0.label } == ["5 horas", "Semanal", "Semanal · Fable"], "claude usage labels")
check(uw.map { $0.usedPercent } == [5, 23, 0], "claude usage percents")
check(uw.first?.resetsAt == ISO8601DateFormatter().date(from: "2026-12-01T03:49:00-05:00")?.timeIntervalSince1970, "claude 5h reset time")
check(uw.count == 3 && uw[2].resetsAt == ISO8601DateFormatter().date(from: "2026-12-06T00:00:00-05:00")?.timeIntervalSince1970, "claude reset without minutes")
let jan = UsageParser.claude("Current week (all models): 1% used · resets Jan 2 at 5pm (America/Panama)", now: ISO8601DateFormatter().date(from: "2026-12-30T12:00:00-05:00")!)
check(jan.first?.resetsAt == ISO8601DateFormatter().date(from: "2027-01-02T17:00:00-05:00")?.timeIntervalSince1970, "claude reset crosses year")
check(UsageParser.claude("Estimated cost: $0.0000").isEmpty, "claude without subscription yields no windows")
let cx = UsageParser.codex(["rateLimits": ["primary": ["usedPercent": 17, "windowDurationMins": 300, "resetsAt": 1796098707], "secondary": ["usedPercent": 11, "windowDurationMins": 10080]]])
check(cx.map { $0.label } == ["5 horas", "Semanal"] && cx.map { $0.usedPercent } == [17, 11], "codex windows by duration")
check(ClaudeModes.isAllowed("acceptEdits", bypassEnabled: false) && !ClaudeModes.isAllowed("bypassPermissions", bypassEnabled: false)
      && ClaudeModes.isAllowed("bypassPermissions", bypassEnabled: true) && !ClaudeModes.isAllowed("rm -rf", bypassEnabled: true), "mode allowlist")

// Botones de saltar: solo los del reproductor.
check(SkipMatcher.kind(texts: ["Saltar"], domClasses: ["ytp-skip-ad-button"]) == "ad", "youtube ad by player class")
check(SkipMatcher.kind(texts: ["Skip Intro"], domClasses: []) == "intro" && SkipMatcher.kind(texts: ["Omitir resumen"], domClasses: []) == "recap", "netflix intro and recap")
check(SkipMatcher.kind(texts: ["Siguiente episodio ▶"], domClasses: []) == "next" && SkipMatcher.kind(texts: ["SALTAR ANUNCIO"], domClasses: []) == "ad", "normalised labels")
for other in ["Skip navigation", "Saltar", "Omitir", "Skip to content", "Saltar al contenido", "Next", "Comprar ahora", ""] {
    check(SkipMatcher.kind(texts: [other], domClasses: ["yt-spec-button"]) == nil, "ignores «\(other)»")
}

// Permiso de 5 días.
let t0 = 1_800_000_000.0, until = TrustPolicy.expiry(from: t0)
check(until - t0 == 5 * 86_400, "trust lasts 5 days")
check(TrustPolicy.isValid(authorizedAt: t0, until: until, now: t0 + 1) && TrustPolicy.isValid(authorizedAt: t0, until: until, now: until - 1), "valid inside window")
check(!TrustPolicy.isValid(authorizedAt: t0, until: until, now: until) && !TrustPolicy.isValid(authorizedAt: t0, until: until, now: until + 86_400), "expired at and after limit")
check(!TrustPolicy.isValid(authorizedAt: nil, until: nil, now: t0), "never authorized is invalid")
check(!TrustPolicy.isValid(authorizedAt: t0, until: until, now: t0 - 3600), "clock set back does not extend")
check(!TrustPolicy.isValid(authorizedAt: t0, until: t0 + 90 * 86_400, now: t0 + 10), "stored expiry longer than 5 days is rejected")

// Permisos en paralelo: terminar otra orden no cierra la que sigue esperando.
func req(_ id: String, _ tool: String?, _ at: Double, kind: RequestKind = .permission) -> PendingRequest {
    PendingRequest(id: id, agent: .claude, sessionKey: "k", sessionId: "s", project: "p", cwd: "/", kind: kind, title: "t", toolName: tool,
                   summary: "x", fullAction: "x", createdAt: at, status: .pending, canDecideFromDock: true, openTarget: OpenTarget(precision: "app", label: "Abrir"))
}
check(RequestMatching.resolved(by: "Bash", exactId: "k#other", pending: [req("k#aaa", "Bash", 1)]) == nil, "another Bash finishing keeps pending permission")
check(RequestMatching.resolved(by: "Edit", exactId: "k#other", pending: [req("k#aaa", "Edit", 1)]) == nil, "another Edit finishing keeps pending permission")
check(RequestMatching.resolved(by: "Bash", exactId: "k#bbb", pending: [req("k#aaa", "Bash", 1), req("k#bbb", "Bash", 2)]) == "k#bbb", "exact input resolves only itself")
check(RequestMatching.resolved(by: "ExitPlanMode", exactId: "k#new", pending: [req("k#aaa", "ExitPlanMode", 1)]) == "k#aaa", "plan with changed input still resolves")
check(RequestMatching.resolved(by: "Bash", exactId: "k#new", pending: [req("k#permission", nil, 1)]) == nil, "unrelated tool keeps notification-only card")
check(RequestMatching.resolved(by: "Bash", exactId: "k#new", pending: [req("k#idle", nil, 1, kind: .idle)]) == nil, "idle card is untouched")

// Historial sin secretos evidentes.
for (input, secret) in [("curl -H 'Authorization: Bearer abc123def456ghi' https://x", "abc123def456ghi"), ("export API_KEY=zzz999secret", "zzz999secret"),
                        ("git push https://user:pa55word@github.com/a/b", "pa55word"), ("echo ghp_ABCDEFGHIJ1234567890", "ABCDEFGHIJ1234567890"),
                        ("login --password 'hunter2 two'", "hunter2"), ("DB_PASSWORD: s3cr3tvalue", "s3cr3tvalue"), ("mysql -u root -ps3cr3tpass db", "s3cr3tpass"),
                        ("curl -d '{\"password\": \"hunter2secret\"}' x", "hunter2secret"), ("sshpass -p 'hunter2secret' ssh a", "hunter2secret"),
                        ("curl -H 'X-Auth: abcdef123456' x", "abcdef123456"), ("curl -u admin:hunter2secret https://x", "hunter2secret"),
                        ("git clone https://deploy:Sup3rSecretValue@example.com/r.git", "Sup3rSecretValue")] {
    check(!Redactor.mask(input).contains(secret), "redacts secret in «\(input.prefix(18))…»")
}
check(Redactor.mask("npm run build && git status") == "npm run build && git status", "normal command untouched")

// Reuniones: solo servicios conocidos por HTTPS.
check(MeetingLink.find(in: [nil, "Entra: https://us02web.zoom.us/j/123456?pwd=x"])?.host == "us02web.zoom.us", "zoom link found")
check(MeetingLink.find(in: ["https://meet.google.com/abc-defg-hij"]) != nil && MeetingLink.find(in: ["https://teams.microsoft.com/l/meetup-join/19x"]) != nil, "meet and teams found")
for bad in ["https://zoom.us.evil.com/j/1", "https://evilzoom.us/j/1", "http://meet.google.com/abc", "https://example.com/j/1", "https://user@meet.google.com/abc", "https://zoom.us/pricing", "file:///Applications/Calculator.app"] {
    check(MeetingLink.find(in: [bad]) == nil, "rejects meeting link \(bad)")
}

// Controles por app.
check(ContextCatalog.profile(bundleId: "us.zoom.xos", windowTitle: nil)?.id == "zoom" && ContextCatalog.profile(bundleId: "com.microsoft.VSCode", windowTitle: nil)?.id == "vscode", "native app profiles")
check(ContextCatalog.profile(bundleId: "com.google.Chrome", windowTitle: "Meet – abc-defg-hij - Google Chrome")?.id == "meet", "meet tab")
check(ContextCatalog.profile(bundleId: "com.google.Chrome", windowTitle: "(3) Un video - YouTube - Google Chrome")?.id == "youtube", "youtube tab")
check(ContextCatalog.profile(bundleId: "com.apple.Safari", windowTitle: "Netflix")?.id == "netflix", "netflix tab")
check(ContextCatalog.profile(bundleId: "com.google.Chrome", windowTitle: "Cómo usar YouTube en tu empresa - Blog") == nil
      && ContextCatalog.profile(bundleId: "com.google.Chrome", windowTitle: "Meeting notes - Docs") == nil
      && ContextCatalog.profile(bundleId: "com.apple.TextEdit", windowTitle: "x - YouTube") == nil, "no false profiles")
check(ContextCatalog.all.allSatisfy { Set($0.buttons.map { $0.id }).count == $0.buttons.count }, "unique button ids")

// Quitar del panel del dock.
check(Dismissal.allowed(state: .finished, pendingKinds: []) && Dismissal.allowed(state: .waitingInput, pendingKinds: [.idle])
      && Dismissal.allowed(state: .unknown, pendingKinds: []) && Dismissal.allowed(state: .disconnected, pendingKinds: []), "idle sessions can be dismissed")
check(!Dismissal.allowed(state: .working, pendingKinds: []) && !Dismissal.allowed(state: .permission, pendingKinds: [])
      && !Dismissal.allowed(state: .waitingInput, pendingKinds: [.question]) && !Dismissal.allowed(state: .unknown, pendingKinds: [.permission]), "busy sessions stay")
check(Dismissal.keepsDismissed(event: "SessionEnd", notificationType: nil) && Dismissal.keepsDismissed(event: "Notification", notificationType: "idle_prompt")
      && !Dismissal.keepsDismissed(event: "UserPromptSubmit", notificationType: nil) && !Dismissal.keepsDismissed(event: "Notification", notificationType: "permission_prompt"), "only real activity revives")

// Idiomas.
check(I18n.resolve(chosen: "", system: "es-PA", available: ["en"]) == "es" && I18n.resolve(chosen: "", system: "fr-FR", available: ["en"]) == "en"
      && I18n.resolve(chosen: "es", system: "en-US", available: ["en"]) == "es", "language resolution")
check(I18n.format("{1} de {0}", ["Ana", 5]) == "5 de Ana" && I18n.format("{0} y {1}", ["{1}", "b"]) == "{1} y b" && I18n.format("{x} {3}", ["a"]) == "{x} {3}", "placeholders")
let langDir = FileManager.default.temporaryDirectory.appendingPathComponent("ncidock-i18n-\(UUID().uuidString)")
try! FileManager.default.createDirectory(at: langDir, withIntermediateDirectories: true)
try! Data("{\"_name\":\"English\",\"Hola {0}\":\"Hi {0}\"}".utf8).write(to: langDir.appendingPathComponent("en.json"))
try! Data("no es json".utf8).write(to: langDir.appendingPathComponent("xx.json"))
I18n.shared.load(directory: langDir)
I18n.shared.selectMac(chosen: "es"); I18n.shared.selectDock("en")
check(tr("Hola {0}", "Ana") == "Hola Ana" && trd("Hola {0}", "Ana") == "Hi Ana" && I18n.shared.choices.map { $0.code } == ["es", "en"], "mac and phone languages are independent")
I18n.shared.selectDock("zz")
check(trd("Hola {0}", "Ana") == "Hola Ana", "unknown phone language falls back to the Mac")
I18n.shared.load(directory: langDir.appendingPathComponent("nada")); I18n.shared.selectDock(nil)
try? FileManager.default.removeItem(at: langDir)

print(failures == 0 ? "ALL PASS" : "\(failures) FAILURES")
// Catálogo de ChatGPT y Codex: solo lectura, ventana de tiempo, sin títulos salvo que se pidan.
do {
    let path = NSTemporaryDirectory() + "ncidock-catalog-\(UUID().uuidString).db"
    defer { try? FileManager.default.removeItem(atPath: path) }
    var db: OpaquePointer?
    sqlite3_open(path, &db)
    let rows = [("c1", "chatgpt:x", "Titulo privado", "2000.5", "", "NULL", "chatgpt", 0),
                ("l1", "local", "Hilo", "1900", "/tmp/mi-proyecto", "'user'", "vscode", 0),
                ("old", "chatgpt:x", "Vieja", "10", "", "NULL", "chatgpt", 0),
                ("gone", "chatgpt:x", "Borrada", "1999", "", "NULL", "chatgpt", 1),
                ("sub", "local", "Hijo", "1998", "/tmp/h", "'subagent'", "vscode", 0)]
    sqlite3_exec(db, "CREATE TABLE local_thread_catalog(thread_id TEXT, host_id TEXT, display_title TEXT, source_updated_at REAL, cwd TEXT, thread_source TEXT, source_kind TEXT, missing_candidate INTEGER)", nil, nil, nil)
    for r in rows { sqlite3_exec(db, "INSERT INTO local_thread_catalog VALUES('\(r.0)','\(r.1)','\(r.2)',\(r.3),'\(r.4)',\(r.5),'\(r.6)',\(r.7))", nil, nil, nil) }
    sqlite3_close(db)
    let hidden = CodexCatalog.recent(path: path, since: 1000, includeTitles: false) ?? []
    check(hidden.map { $0.id } == ["c1", "l1"] && hidden.allSatisfy { $0.title == nil } && hidden[0].cloud && !hidden[1].cloud, "codex catalog: window, filters and hidden titles")
    check(CodexCatalog.recent(path: path, since: 1000, includeTitles: true)?.first?.title == "Titulo privado", "codex catalog: titles only on request")
    let cards = CodexCatalog.sessions(hidden, hooked: [], dismissed: [:], untitled: "Conversación", noProject: "Sin proyecto", detail: "d")
    check(cards.map { $0.project } == ["Conversación", "mi-proyecto"] && cards.map { $0.agent } == [.chatgpt, .codex] && cards.allSatisfy { $0.state == .recent }, "codex catalog: cards")
    check(CodexCatalog.sessions(hidden, hooked: ["codex:l1"], dismissed: ["chatgpt:c1": 2000.5], untitled: "u", noProject: "n", detail: "d").isEmpty, "codex catalog: hook and dismissed omitted")
    check(CodexCatalog.sessions(hidden, hooked: [], dismissed: ["chatgpt:c1": 1990], untitled: "u", noProject: "n", detail: "d").count == 2, "codex catalog: dismissed returns with new activity")
    check(CodexCatalog.recent(path: path + ".no", since: 0, includeTitles: false) == nil, "codex catalog: missing file")
    check(Dismissal.allowed(state: .recent, pendingKinds: []), "recent activity can be removed")
}

// Actualizaciones: versiones, formato y procedencia de las descargas.
do {
    let man = "https://github.com/acme/dock/releases/latest/download/update.json", sha = String(repeating: "a", count: 64)
    func js(_ v: String = "0.8.0", _ url: String = "https://github.com/acme/dock/releases/download/v0.8.0/NCIDock.zip", _ h: String? = nil, schema: Int = 1) -> Data {
        Data("{\"schema\":\(schema),\"version\":\"\(v)\",\"notes\":{\"es\":\"Novedades\",\"en\":\"News\"},\"mac\":{\"url\":\"\(url)\",\"sha256\":\"\(h ?? sha)\"}}".utf8)
    }
    check(UpdateCheck.isNewer("0.7.10", than: "0.7.9") && UpdateCheck.isNewer("0.8.0", than: "0.7.4-sideload") && !UpdateCheck.isNewer("0.7.4", than: "0.7.4") && !UpdateCheck.isNewer("0.7.3", than: "0.7.4"), "update: version order")
    check(UpdateCheck.parse(js(), manifestURL: man, lang: "en")?.notes == "News" && UpdateCheck.parse(js(), manifestURL: man, lang: "fr")?.notes == "News" && UpdateCheck.parse(js(), manifestURL: man, lang: "es")?.version == "0.8.0", "update: parse and notes language")
    check(UpdateCheck.parse(js("0.8.0", "https://github.com/acme/dock/releases/download/v0.8.0/NCIDock.zip", "abc"), manifestURL: man, lang: "es") == nil && UpdateCheck.parse(js("latest"), manifestURL: man, lang: "es") == nil
          && UpdateCheck.parse(js(schema: 2), manifestURL: man, lang: "es") == nil && UpdateCheck.parse(Data("<html>".utf8), manifestURL: man, lang: "es") == nil, "update: malformed manifests rejected")
    check(UpdateCheck.parse(js("0.8.0", "https://github.com/evil/dock/releases/download/v1/x.zip"), manifestURL: man, lang: "es") == nil
          && UpdateCheck.parse(js("0.8.0", "http://github.com/acme/dock/releases/download/v1/x.zip"), manifestURL: man, lang: "es") == nil
          && !UpdateCheck.allowedDownload(manifestURL: man, url: "https://github.com/acme/dock/releases/download/../../x", allowInsecure: false), "update: downloads must stay in the same release over HTTPS")
    check(UpdateCheck.allowedDownload(manifestURL: "http://127.0.0.1:8765/update.json", url: "http://127.0.0.1:8765/a.zip", allowInsecure: true)
          && !UpdateCheck.allowedDownload(manifestURL: "http://127.0.0.1:8765/update.json", url: "http://127.0.0.1:8765/a.zip", allowInsecure: false)
          && UpdateCheck.isLoopback("http://127.0.0.1:8765/x") && !UpdateCheck.isLoopback("http://evil.example/x"), "update: local test server only on loopback")
}

exit(failures == 0 ? 0 : 1)
