package nl.constantdynamics.powerbooster.data

import kotlinx.serialization.Serializable
import nl.constantdynamics.powerbooster.planner.Proposal

enum class Style { SUNRISE, CITRUS, GLOW }
enum class Mode { SYSTEM, LIGHT, DARK }

/** The tablet link: the key never leaves the phone except in the QR code the user shows to their own tablet. */
@Serializable
data class TabletLink(
    val key: String,
    val room: String,
    val manualAddress: String? = null,
    val lastSeen: Long = 0,
    val lastAddress: String? = null,
)

/** Everything the app remembers besides the plan settings. */
@Serializable
data class AppPrefs(
    val onboardingDone: Boolean = false,
    val style: Style = Style.SUNRISE,
    val mode: Mode = Mode.SYSTEM,
    val notificationsOn: Boolean = true,
    val morningOn: Boolean = true,
    val safetySeen: Boolean = false,
    /** Accepted learned shifts: "<slot>@<weekday or DAYTYPE>" → minutes. */
    val learned: Map<String, Int> = emptyMap(),
    val declined: Set<String> = emptySet(),
    val openProposals: List<Proposal> = emptyList(),
    /** The last plan date whose log was written. */
    val closedThrough: String? = null,
    val updateCheck: Boolean = true,
    val lastUpdateCheck: Long = 0,
    val updateVersion: String? = null,
    val updateUrl: String? = null,
    val tablet: TabletLink? = null,
    val counter: Int = 0,
)
