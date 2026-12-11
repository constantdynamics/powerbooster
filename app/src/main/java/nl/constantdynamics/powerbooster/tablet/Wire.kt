package nl.constantdynamics.powerbooster.tablet

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/*
 * What goes between the phone and Tep (docs/TEP.md). The phone sends its day ready to show: all words are already
 * in Dutch, times are local ISO date-times, icons are Phosphor names. Tep sends back what was tapped on the tablet.
 */

/** The outer JSON of a request or answer; only [room] and [seq] are readable without the key. */
@Serializable
data class Envelope(
    val v: Int = 1,
    val room: String? = null,
    val seq: Long = 0,
    val blob: String? = null,
    /** Set by Tep instead of [blob]: "unknown-room", "replay" or "bad". */
    val error: String? = null,
    /** With "replay": the last sequence number Tep accepted. */
    val last: Long? = null,
)

@Serializable
data class SyncRequest(
    val sentAt: Long,
    /** Ids of tablet actions the phone has applied; Tep forgets them. */
    val acked: List<String> = emptyList(),
    val day: TabletDay? = null,
)

@Serializable
data class SyncResponse(
    val actions: List<TabletAction> = emptyList(),
    val tep: String? = null,
)

@Serializable
data class TabletDay(
    val date: String,
    val title: String,
    val dayType: String,
    val wake: String,
    val bed: String,
    /** Minutes before a moment that it counts as "now" (the reminder lead). */
    val lead: Int,
    /** Minutes after its time before a missed moment moves on. */
    val grace: Int,
    val checkedIn: Boolean,
    val moments: List<TabletMoment>,
    val progress: List<TabletCount>,
    val week: Int? = null,
)

@Serializable
data class TabletMoment(
    val id: String,
    /** coffee, water, tea, movement, walk */
    val kind: String,
    val icon: String,
    val title: String,
    val sub: String = "",
    val why: String = "",
    val time: String? = null,
    val end: String? = null,
    /** open, done, skipped, missed */
    val status: String,
    val doneAt: String? = null,
    val bonus: Boolean = false,
    val steps: List<String> = emptyList(),
    val choices: List<TabletChoice> = emptyList(),
    /** An open movement moment whose exercise has a film: where Tep fetches it (WebP, animated, no backdrop). */
    val film: String? = null,
)

@Serializable
data class TabletChoice(val id: String, val title: String, val sub: String = "", val icon: String)

@Serializable
data class TabletCount(val kind: String, val label: String, val done: Int, val target: Int, val unit: String = "")

/**
 * Tapped on the tablet. [type]: done, undo, later ([minutes]), choose ([choiceId]) or wake: today started at [time]
 * ("HH:mm", not in the future; [momentId] is "wake").
 */
@Serializable
data class TabletAction(
    val id: String,
    val type: String,
    val momentId: String,
    val date: String,
    val minutes: Int = 0,
    val choiceId: String? = null,
    val at: Long = 0,
    val time: String? = null,
)

val WireJson = Json { ignoreUnknownKeys = true; encodeDefaults = false; explicitNulls = false }
