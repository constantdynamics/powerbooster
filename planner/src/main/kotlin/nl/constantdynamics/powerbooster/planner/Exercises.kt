package nl.constantdynamics.powerbooster.planner

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.temporal.IsoFields
import kotlin.random.Random

enum class ExerciseCategory { NECK_SHOULDERS, ARMS_WRISTS, BACK_CORE, LEGS_HIPS, MOBILITY, FULL_BODY, BREATH_EYES }
enum class Intensity { CALM, MODERATE, BRISK }
enum class Equipment { NONE, CHAIR, WALL, DESK, STAIRS }

@Serializable
data class Exercise(
    val id: String,
    val name: String,
    val category: ExerciseCategory,
    val bodyPart: String,
    val durationSec: Int,
    val reps: Int? = null,
    val perSide: Boolean = false,
    val steps: List<String>,
    val stepSec: List<Int>,
    val intensity: Intensity,
    val easier: String,
    val officeSuitable: Boolean,
    val equipment: Equipment,
    val safety: String,
    val energizer: Boolean = false,
    /** Something to do together with (young) children; only offered on a papadag. */
    val kids: Boolean = false,
) {
    val durationMin: Int get() = (durationSec + 59) / 60
    /** Breathing and eye exercises rest the body; they do not count as breaking a long stretch of sitting. */
    val isPhysical: Boolean get() = category != ExerciseCategory.BREATH_EYES
}

class ExerciseLibrary(val all: List<Exercise>) {
    private val byId = all.associateBy { it.id }
    operator fun get(id: String?): Exercise? = id?.let { byId[it] }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }
        fun parse(text: String): ExerciseLibrary = ExerciseLibrary(json.decodeFromString<List<Exercise>>(text))

        /** The Dutch library shipped inside this module. */
        fun bundled(locale: String = "nl"): ExerciseLibrary {
            val stream = ExerciseLibrary::class.java.getResourceAsStream("/exercises/$locale.json")
                ?: ExerciseLibrary::class.java.getResourceAsStream("/exercises/nl.json")
                ?: error("exercise library missing")
            return parse(stream.bufferedReader(Charsets.UTF_8).use { it.readText() })
        }
    }
}

@Serializable
data class ExercisePrefs(
    val favorites: Set<String> = emptySet(),
    val excluded: Set<String> = emptySet(),
)

/** What earlier days of the same week used, so this week stays varied. */
data class WeekHistory(
    /** Exercise ids planned on other days of this ISO week. */
    val usedIds: Set<String> = emptySet(),
    /** Categories per date, for rotating body parts. */
    val categoriesByDate: Map<LocalDate, List<ExerciseCategory>> = emptyMap(),
)

/**
 * Chooses exercises: discreet ones on office days, livelier ones at home, no repeats within a week while the
 * library allows it, body parts rotating over the week, favourites a bit more often, excluded ones never.
 * Fully deterministic for a given date, so reloading a day never changes its exercises.
 */
class ExercisePicker(private val library: ExerciseLibrary, private val prefs: ExercisePrefs) {

    fun pick(
        date: LocalDate,
        dayType: DayType,
        slot: Int,
        history: WeekHistory,
        alreadyToday: List<String>,
        avoid: Set<String> = emptySet(),
        smaller: Boolean = false,
        /** Something with the children (a papadag before going outside); falls back to the usual pick. */
        kids: Boolean = false,
    ): Exercise? {
        val today = alreadyToday.mapNotNull { library[it] }
        val usual = library.all.filter {
            it.id !in prefs.excluded && it.id !in avoid && it.id !in alreadyToday && it.isPhysical &&
                (dayType != DayType.OFFICE || it.officeSuitable) &&
                (!smaller || (it.durationSec <= 150 && it.intensity != Intensity.BRISK))
        }
        val pool = if (kids) usual.filter { it.kids }.ifEmpty { usual.filter { !it.kids } } else usual.filter { !it.kids }
        if (pool.isEmpty()) return null
        val yesterday = history.categoriesByDate[date.minusDays(1)].orEmpty()
        val weekCategoryUse = history.categoriesByDate.values.flatten().groupingBy { it }.eachCount()
        val todayCategories = today.map { it.category }.toSet()

        fun cost(e: Exercise): Int {
            var c = 0
            if (e.id in history.usedIds) c += 1000
            if (e.category in todayCategories) c += 200
            if (e.category in yesterday) c += 60
            c += (weekCategoryUse[e.category] ?: 0) * 15
            c += when (dayType) {
                DayType.OFFICE -> if (e.intensity == Intensity.BRISK) 50 else 0
                DayType.HOME, DayType.PAPA -> when (e.intensity) { Intensity.BRISK -> 0; Intensity.MODERATE -> 10; Intensity.CALM -> 40 }
                DayType.WEEKEND -> when (e.intensity) { Intensity.CALM -> 20; else -> 0 }
            }
            if (e.id in prefs.favorites) c -= 30
            return c
        }

        val best = pool.minOf { cost(it) }
        val candidates = pool.filter { cost(it) <= best + 10 }.sortedBy { it.id }
        val week = date.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)
        val random = Random(date.toEpochDay() * 31 + slot * 7 + week)
        return candidates[random.nextInt(candidates.size)]
    }

    /** Short calm exercises for a quick win or a smaller version of a moment. */
    fun quick(seed: Long, count: Int, avoid: Set<String>, office: Boolean, categories: Set<ExerciseCategory>? = null): List<Exercise> {
        val pool = library.all.filter {
            it.id !in prefs.excluded && it.id !in avoid && it.durationSec <= 180 && !it.kids &&
                (!office || it.officeSuitable) && (categories == null || it.category in categories)
        }
        val preferred = pool.filter { it.energizer }.ifEmpty { pool }
        val random = Random(seed)
        return preferred.sortedBy { it.id }.shuffled(random).sortedByDescending { it.id in prefs.favorites }.take(count)
    }

    /** Activities with the children for a papadag, varied by [seed]. */
    fun withKids(seed: Long, count: Int, avoid: Set<String>): List<Exercise> =
        library.all.filter { it.kids && it.id !in prefs.excluded && it.id !in avoid }
            .sortedBy { it.id }.shuffled(Random(seed)).sortedByDescending { it.id in prefs.favorites }.take(count)
}
