package nl.constantdynamics.powerbooster.data

import kotlinx.serialization.Serializable
import nl.constantdynamics.powerbooster.planner.Proposal

enum class Style { SUNRISE, CITRUS, GLOW }
enum class Mode { SYSTEM, LIGHT, DARK }

/** The tablet link: the key never leaves the phone except in the QR code the user shows to their own tablet. */
@Serializable
data class TabletLink(
    /** The master key M from the QR code (base64url, 32 bytes). Never leaves the phone except in the QR code. */
    val key: String,
    val room: String,
    val manualAddress: String? = null,
    /** Epoch ms of the last successful exchange; 0 = Tep has not answered yet (QR not scanned). */
    val lastSeen: Long = 0,
    val lastAddress: String? = null,
    /** Last sequence number sent; every request uses a higher one, so a recorded request cannot be replayed. */
    val seq: Long = 0,
    /** Ids of tablet actions already applied (the newest 100), sent back so Tep can forget them. */
    val applied: List<String> = emptyList(),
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
    /** Which one-time changes to the stored settings were made (see Store.migrate). */
    val settingsVersion: Int = 0,
)
