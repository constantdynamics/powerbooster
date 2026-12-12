package nl.constantdynamics.powerbooster

import nl.constantdynamics.powerbooster.tablet.TabletResult
import nl.constantdynamics.powerbooster.tablet.TabletStatus

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import nl.constantdynamics.powerbooster.data.AppPrefs
import nl.constantdynamics.powerbooster.data.Repository
import nl.constantdynamics.powerbooster.data.Today
import nl.constantdynamics.powerbooster.planner.BusyPeriod
import nl.constantdynamics.powerbooster.planner.CatchUp
import nl.constantdynamics.powerbooster.planner.CatchUpOffer
import nl.constantdynamics.powerbooster.planner.CatchUpOption
import nl.constantdynamics.powerbooster.planner.Choice
import nl.constantdynamics.powerbooster.planner.Choices
import nl.constantdynamics.powerbooster.planner.DayPlan
import nl.constantdynamics.powerbooster.planner.ExercisePicker
import nl.constantdynamics.powerbooster.planner.ExercisePrefs
import nl.constantdynamics.powerbooster.planner.Fix
import nl.constantdynamics.powerbooster.planner.Kind
import nl.constantdynamics.powerbooster.planner.Learner
import nl.constantdynamics.powerbooster.planner.Planner
import nl.constantdynamics.powerbooster.planner.Proposal
import nl.constantdynamics.powerbooster.planner.Settings
import nl.constantdynamics.powerbooster.planner.SleepQuality
import nl.constantdynamics.powerbooster.planner.DayType
import nl.constantdynamics.powerbooster.system.Updates
import nl.constantdynamics.powerbooster.ui.common.Texts
import java.time.LocalDateTime
import java.time.LocalTime

/** One-off messages for the snackbar, optionally with an undo. */
data class Message(val text: String, val undoMomentId: String? = null)

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val c = app.container
    val repo: Repository = c.repo
    val library = c.library
    val texts = Texts(app.resources, c.library)

    private val _now = MutableStateFlow(AppClock.now())
    val now: StateFlow<LocalDateTime> = _now

    val today: StateFlow<Today?> = repo.today
    val settings: StateFlow<Settings?> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val prefs: StateFlow<AppPrefs?> = repo.prefs.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val exercisePrefs: StateFlow<ExercisePrefs> = repo.exercisePrefs.stateIn(viewModelScope, SharingStarted.Eagerly, ExercisePrefs())

    private val _weekPercent = MutableStateFlow<Int?>(null)
    val weekPercent: StateFlow<Int?> = _weekPercent

    /** A moment to open, from a tap on its reminder (MainActivity.EXTRA_MOMENT). */
    val openMoment = MutableStateFlow<String?>(null)

    private val _messages = MutableSharedFlow<Message>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    /** How often each option was picked lately, so favourite forms come first. */
    private var optionCounts: Map<String, Int> = emptyMap()
    private var rewardSeed = 0

    init {
        viewModelScope.launch {
            while (true) {
                _now.value = AppClock.now()
                runCatching { repo.ensureToday() }
                delay(20_000)
            }
        }
        viewModelScope.launch {
            today.filterNotNull().collect { t -> _weekPercent.value = repo.weekPercent(t.plan) }
        }
        viewModelScope.launch {
            optionCounts = Learner.optionCounts(repo.log(), AppClock.now().toLocalDate())
            checkForUpdate()
        }
    }

    fun tick() { _now.value = AppClock.now() }

    private fun change(message: String? = null, undoId: String? = null, block: (DayPlan, LocalDateTime) -> DayPlan) {
        viewModelScope.launch {
            repo.update(change = block)
            tick()
            message?.let { _messages.emit(Message(it, undoId)) }
        }
    }

    private fun reward() = texts.reward(rewardSeed++ + AppClock.now().minute)

    // ---- Moments ----

    fun done(id: String) = change(reward(), id) { p, now -> Planner.markDone(p, id, now) }
    fun undoDone(id: String) = change { p, now -> Planner.undoDone(p, id, now) }
    /** Ticked off afterwards, with the time it really happened. */
    fun doneAt(id: String, at: LocalDateTime) = change(reward(), id) { p, now -> Planner.markDone(p, id, minOf(at, now), now = now) }
    /** Corrects the time of something already done. */
    fun setDoneTime(id: String, at: LocalDateTime) = change { p, now -> Planner.setDoneTime(p, id, minOf(at, now), now) }

    /** Today started at another time (woke up earlier or later than planned). */
    fun changeWake(wake: LocalTime) = viewModelScope.launch {
        repo.changeWake(wake)
        tick()
        _messages.emit(Message(texts.s(R.string.wake_changed, nl.constantdynamics.powerbooster.ui.common.hm(wake))))
    }

    /** The plan as if the day had started at [wake]; for the live preview while dragging the wake-up block. */
    fun wakePreview(plan: DayPlan, wake: LocalTime): DayPlan =
        settings.value?.let { repo.wakeDraft(plan, wake, AppClock.now(), it) } ?: plan
    fun later(id: String, minutes: Int) = change { p, now -> Planner.snooze(p, id, minutes, now) }
    fun skip(id: String) = change { p, now -> Planner.skip(p, id, now) }
    fun move(id: String, time: LocalDateTime) = change { p, now -> Planner.move(p, id, time, now) }
    fun unpin(id: String) = change { p, now -> Planner.unpin(p, id, now) }
    fun decaf(id: String) = change { p, now -> Planner.convertToDecafTea(p, id, now) }
    fun amount(id: String, ml: Int) = change { p, now -> Planner.setAmount(p, id, ml, now) }
    fun smaller(id: String) = change { p, now -> Planner.useSmallerVersion(p, id, null, now) }

    fun applyFix(id: String, fix: Fix) = when (fix) {
        is Fix.MoveTo -> move(id, fix.time)
        Fix.DecafTea -> decaf(id)
        is Fix.Amount -> amount(id, fix.ml)
    }

    fun choices(id: String): List<Choice> {
        val plan = today.value?.plan ?: return emptyList()
        return Choices.forMoment(plan, id, library, exercisePrefs.value, AppClock.now(), optionCounts)
    }

    fun choose(id: String, choice: Choice) = change(reward(), id) { p, now -> Choices.applyToMoment(p, id, choice, now) }

    fun swapExercise(id: String) = viewModelScope.launch {
        val plan = today.value?.plan ?: return@launch
        val m = plan.moment(id) ?: return@launch
        val picker = ExercisePicker(library, exercisePrefs.value)
        val used = plan.moments.mapNotNull { it.exerciseId }
        val history = repo.weekHistory(plan.date)
        // Something with the children stays something with the children.
        val kids = library[m.exerciseId]?.kids == true
        val other = picker.pick(plan.date, plan.dayType, (plan.revision + 1) * 7, history, used, avoid = setOfNotNull(m.exerciseId), smaller = m.smaller, kids = kids)
            ?: return@launch
        repo.update { p, now -> Planner.swapExercise(p, id, other.id, other.durationMin.coerceAtLeast(1), now) }
        tick()
    }

    // ---- Energizer and catch-up ----

    fun energizer(need: nl.constantdynamics.powerbooster.planner.EnergyNeed): List<Choice> {
        val plan = today.value?.plan ?: return emptyList()
        return Choices.energizer(need, plan, AppClock.now(), library, exercisePrefs.value)
    }

    fun applyEnergizer(choice: Choice) =
        change(texts.s(R.string.energizer_logged)) { p, now -> Choices.applyEnergizer(p, choice, now, texts.choice(choice)) }

    fun catchUpOffers(): List<CatchUpOffer> {
        val plan = today.value?.plan ?: return emptyList()
        return CatchUp.offers(plan, AppClock.now(), library, exercisePrefs.value)
    }

    fun catchUp(offer: CatchUpOffer, option: CatchUpOption) = change(if (option is CatchUpOption.DrinkNow) reward() else null) { p, now ->
        CatchUp.apply(p, offer, option, now, texts.s(R.string.title_water))
    }

    // ---- Plan ----

    fun undo() = viewModelScope.launch { repo.undo(); tick() }
    fun redo() = viewModelScope.launch { repo.redo(); tick() }
    fun reset() = change(texts.s(R.string.plan_reset_done)) { p, now -> Planner.resetProposal(p, now) }
    fun addBusy(start: LocalDateTime, end: LocalDateTime, label: String) =
        change { p, now -> Planner.addBusy(p, BusyPeriod("busy-" + System.currentTimeMillis(), start, end, label), now) }
    fun removeBusy(id: String) = change { p, now -> Planner.removeBusy(p, id, now) }

    // ---- Check-in ----

    suspend fun draftInputs() = repo.draftInputs()
    fun draft(old: DayPlan, type: DayType, wake: LocalTime, sleep: SleepQuality?, inputs: Repository.DraftInputs) =
        repo.draft(old, type, wake, sleep, AppClock.now(), inputs)

    fun startDay(arranged: DayPlan, sleep: SleepQuality?, score: Int?) = viewModelScope.launch {
        repo.startDay(arranged, sleep, score)
        nl.constantdynamics.powerbooster.notify.Notifier.cancelMorning(getApplication())
        tick()
    }

    /** "Hoe heb je geslapen?" in one tap on Vandaag: now is the time you got up, and the day starts. */
    fun quickCheckIn(score: Int) = viewModelScope.launch {
        val plan = repo.quickCheckIn(score)
        nl.constantdynamics.powerbooster.notify.Notifier.cancelMorning(getApplication())
        tick()
        if (plan.checkedIn) _messages.emit(Message(texts.s(R.string.sleep_started, nl.constantdynamics.powerbooster.ui.common.hm(plan.anchors.wake))))
    }

    fun skipCheckIn() = change { p, _ -> Planner.checkIn(p, p.sleep, p.sleepScore) }

    // ---- Settings ----

    fun saveSettings(s: Settings, notificationsOn: Boolean, morningOn: Boolean, updateToday: Boolean) = viewModelScope.launch {
        repo.saveSettings(s)
        repo.updatePrefs { it.copy(notificationsOn = notificationsOn, morningOn = morningOn) }
        if (updateToday) repo.regenerate() else today.value?.plan?.let { repo.afterChange(it) }
        _messages.emit(Message(texts.s(R.string.saved)))
    }

    fun finishOnboarding(s: Settings) = viewModelScope.launch {
        repo.saveSettings(s)
        repo.updatePrefs { it.copy(onboardingDone = true) }
        repo.regenerate()
    }

    fun updatePrefs(change: (AppPrefs) -> AppPrefs) = viewModelScope.launch { repo.updatePrefs(change) }

    fun setFavorite(id: String, on: Boolean) = viewModelScope.launch { repo.setFavorite(id, on) }
    fun setExcluded(id: String, on: Boolean) = viewModelScope.launch {
        repo.setExcluded(id, on)
        if (on) _messages.emit(Message(texts.s(R.string.ex_excluded)))
    }

    fun answer(p: Proposal, yes: Boolean) = viewModelScope.launch {
        repo.answerProposal(p, yes)
        if (yes) _messages.emit(Message(texts.s(R.string.learn_applied, p.weekday?.let { texts.weekdayLong(it) } ?: "")))
    }

    fun resetLearned(key: String) = viewModelScope.launch { repo.resetLearned(key) }

    fun say(text: String) { _messages.tryEmit(Message(text)) }

    // ---- Tablet (Tep) ----

    val tabletStatus: StateFlow<TabletStatus> = c.tablet.status
    fun tabletSyncSoon() = c.tablet.requestSoon()
    suspend fun tabletSync(): TabletResult = c.tablet.sync()
    fun tabletNewLink() = viewModelScope.launch { c.tablet.newLink() }
    fun tabletUnlink() = viewModelScope.launch { c.tablet.unlink() }
    fun tabletAddress(text: String?) = viewModelScope.launch {
        c.tablet.setManualAddress(text)
        c.tablet.sync()
    }

    // ---- Backup and updates ----

    suspend fun exportBackup(): String = repo.exportBackup()
    suspend fun importBackup(text: String) = repo.importBackup(text)

    fun checkForUpdate(force: Boolean = false) = viewModelScope.launch {
        val p = repo.prefsNow()
        if (!force && (!p.updateCheck || System.currentTimeMillis() - p.lastUpdateCheck < 12 * 3600_000L)) return@launch
        val latest = Updates.latest()
        repo.updatePrefs {
            it.copy(
                lastUpdateCheck = System.currentTimeMillis(),
                updateVersion = latest?.takeIf { r -> Updates.isNewer(r.version, BuildConfig.VERSION_NAME) }?.version,
                updateUrl = latest?.takeIf { r -> Updates.isNewer(r.version, BuildConfig.VERSION_NAME) }?.apkUrl,
            )
        }
    }
}
