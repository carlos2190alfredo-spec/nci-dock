package com.nciautomation.dock.net

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Espejo de mac/Sources/DockCore/Models.swift

@Serializable
data class AgentSession(
    val key: String, val agent: String, val sessionId: String, val project: String, val cwd: String = "",
    val state: String, val lastActivity: Double, val lastEvent: String = "", val source: String = "hook",
    val detail: String? = null, val surface: String? = null, val effort: String? = null, val mode: String? = null, val model: String? = null,
    val turnStartedAt: Double? = null, val doneAt: Double? = null, val turnSec: Double? = null,
)

@Serializable
data class OpenTarget(val precision: String, val label: String)

@Serializable
data class QuestionOption(val label: String, val description: String = "")

@Serializable
data class QuestionSpec(val question: String, val header: String = "", val multiSelect: Boolean = false, val options: List<QuestionOption> = emptyList())

@Serializable
data class RunningApp(
    val pid: Int, val key: String, val name: String, val active: Boolean, val hidden: Boolean, val minimized: Boolean,
    val canQuit: Boolean, val icon: String? = null,
)

@Serializable
data class RemoteState(val enabled: Boolean = false, val expiresAt: Double? = null, val allowed: Boolean = false)

@Serializable
data class MacNotice(val id: String, val app: String = "", val title: String, val body: String = "", val at: Double)

@Serializable
data class PendingRequest(
    val id: String, val agent: String, val sessionKey: String, val sessionId: String, val project: String, val cwd: String = "",
    val kind: String, val title: String, val toolName: String? = null, val summary: String, val fullAction: String = "",
    val createdAt: Double, val status: String, val canDecideFromDock: Boolean, val openTarget: OpenTarget,
    val questions: List<QuestionSpec>? = null, val partial: Boolean = false, val why: String? = null,
)

@Serializable
data class MacMetrics(
    val readAt: Double, val batteryPercent: Int? = null, val charging: Boolean? = null, val onAC: Boolean? = null,
    val cpuPercent: Double, val memoryPressure: String, val memoryUsedPercent: Double, val thermal: String = "nominal",
    val uptimeSec: Double = 0.0,
)

@Serializable
data class ProcessUsage(val name: String, val cpuPercent: Double, val memoryMB: Double)

@Serializable
data class MediaState(val source: String, val playing: Boolean, val title: String, val artist: String, val canControl: Boolean, val readAt: Double)

@Serializable
data class DockTimer(
    val id: String, val label: String, val durationSec: Double, val state: String, val endsAt: Double? = null,
    val remainingSec: Double, val alertOn: String, val origin: String, val updatedAt: Double,
    val phase: String? = null, val cycle: Int? = null, val cycles: Int? = null,
)

@Serializable
data class Integration(val id: String, val name: String, val status: String, val note: String)

@Serializable
data class SystemInfo(
    val cores: List<Double> = emptyList(), val cpuHistory: List<Double> = emptyList(), val netHistory: List<Double> = emptyList(),
    val netDownBps: Double = 0.0, val netUpBps: Double = 0.0, val diskFreeGB: Double? = null, val diskTotalGB: Double? = null,
    val memAppGB: Double = 0.0, val memWiredGB: Double = 0.0, val memCompressedGB: Double = 0.0, val memTotalGB: Double = 0.0,
    val batteryHealthPercent: Int? = null, val batteryCycles: Int? = null,
)

@Serializable
data class ControlState(val volume: Int? = null, val outputMuted: Boolean? = null, val micMuted: Boolean? = null, val mediaKeysAllowed: Boolean = false)

@Serializable
data class DockAction(val id: String, val kind: String, val title: String, val active: Boolean? = null)

@Serializable
data class AgendaEvent(val title: String, val calendar: String, val start: Double, val end: Double, val joinable: Boolean? = null)

@Serializable
data class DecisionRecord(
    val id: String, val at: Double, val agent: String, val project: String, val title: String, val summary: String = "",
    val outcome: String, val via: String = "app",
)

@Serializable
data class ContextButton(val id: String, val label: String)

@Serializable
data class ContextState(val id: String, val title: String, val buttons: List<ContextButton> = emptyList())

@Serializable
data class Agenda(val status: String, val next: AgendaEvent? = null)

@Serializable
data class ProjectStat(val project: String, val agent: String, val workingSec: Double, val waitingSec: Double)

@Serializable
data class DayStats(
    val day: String, val approved: Int = 0, val denied: Int = 0, val elsewhere: Int = 0,
    val focusMinutes: Double = 0.0, val focusSessions: Int = 0, val projects: List<ProjectStat> = emptyList(),
)

@Serializable
data class UsageWindow(val label: String, val usedPercent: Double, val resetsAt: Double? = null)

@Serializable
data class ProviderUsage(val provider: String, val windows: List<UsageWindow> = emptyList(), val readAt: Double, val plan: String? = null, val error: String? = null)

@Serializable
data class SkipAction(val kind: String, val label: String)

@Serializable
data class NowPlaying(val app: String, val title: String? = null, val playing: Boolean)

@Serializable
data class LaunchableApp(val key: String, val name: String, val running: Boolean = false, val icon: String? = null)

@Serializable
data class DockSnapshot(
    val seq: Int, val serverTime: Double, val macName: String, val macState: String,
    val agents: List<AgentSession> = emptyList(), val requests: List<PendingRequest> = emptyList(),
    val metrics: MacMetrics? = null, val media: MediaState? = null, val timers: List<DockTimer> = emptyList(),
    val integrations: List<Integration> = emptyList(),
    val system: SystemInfo? = null, val controls: ControlState? = null, val actions: List<DockAction>? = null,
    val agenda: Agenda? = null, val stats: List<DayStats>? = null,
    val remote: RemoteState? = null, val notices: List<MacNotice>? = null, val noticesStatus: String? = null,
    val trustUntil: Double? = null, val nowPlaying: NowPlaying? = null, val skips: List<SkipAction>? = null, val usage: List<ProviderUsage>? = null, val keepAwake: Boolean? = null, val lowPower: Boolean? = null, val allowBypass: Boolean? = null,
    val context: ContextState? = null, val helperVersion: String? = null,
)

@Serializable
data class ClientCommand(
    val type: String, val requestId: String? = null, val decision: String? = null, val timerAction: String? = null,
    val timerId: String? = null, val minutes: Double? = null, val label: String? = null, val alertOn: String? = null,
    val mediaAction: String? = null, val key: String? = null, val level: Int? = null, val actionId: String? = null,
    val op: String? = null, val dx: Double? = null, val dy: Double? = null, val mods: List<String>? = null, val text: String? = null,
    val pid: Int? = null, val appKey: String? = null, val known: List<String>? = null, val answers: List<String>? = null,
    val mode: String? = null, val agent: String? = null, val appVersion: String? = null,
    val lang: String? = null,
)

@Serializable
data class ServerMessage(
    val type: String, val snapshot: DockSnapshot? = null, val processes: List<ProcessUsage>? = null,
    val ok: Boolean? = null, val message: String? = null, val requestId: String? = null, val apps: List<RunningApp>? = null,
    val installed: List<LaunchableApp>? = null, val history: List<DecisionRecord>? = null,
)

val DockJson = Json { ignoreUnknownKeys = true; explicitNulls = false; encodeDefaults = false }
