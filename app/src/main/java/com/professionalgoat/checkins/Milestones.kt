package com.professionalgoat.checkins

import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** The six things a manager owes HR for every new hire. */
enum class Milestone(val key: String, val label: String, val short: String) {
    D30("30d", "30-day check-in", "30"),
    D60("60d", "60-day check-in", "60"),
    D90("90d", "90-day check-in", "90"),
    EVAL90("eval90", "90-day evaluation", "Eval"),
    M6("6m", "6-month check-in", "6 mo"),
    Y1("1y", "1-year check-in", "1 yr");

    fun dueOn(start: LocalDate): LocalDate = when (this) {
        D30 -> start.plusDays(30)
        D60 -> start.plusDays(60)
        D90, EVAL90 -> start.plusDays(90)
        M6 -> start.plusMonths(6)
        Y1 -> start.plusYears(1)
    }

    companion object {
        fun byKey(key: String): Milestone? = entries.find { it.key == key }
    }
}

/** CLOSED: not received and no longer owed, because the person has left. */
enum class Status { DONE, OVERDUE, DUE_SOON, UPCOMING, CLOSED }

/** "Due soon" opens this many days before the due day. */
const val DUE_SOON_DAYS = 14L

/**
 * One new hire and what has been turned in for them. [done] maps a
 * milestone key to the epoch day it was received.
 */
data class Hire(
    val id: String,
    val name: String,
    val department: String,
    val manager: String,
    val managerEmail: String,
    /** The date the check-ins count from. For a rehire this is the new hire date. */
    val startEpochDay: Long,
    val done: Map<String, Long> = emptyMap(),
    /** Came back: the sheet carried a New Hire Date, and that is what [startEpochDay] holds. */
    val rehire: Boolean = false,
    /** A rehire's original hire date, kept for the record. */
    val firstHireEpochDay: Long? = null,
    /** The day they left, when they have. Nothing further is owed for them. */
    val terminatedEpochDay: Long? = null,
) {
    val start: LocalDate get() = LocalDate.ofEpochDay(startEpochDay)

    fun due(m: Milestone): LocalDate = m.dueOn(start)

    fun doneOn(m: Milestone): LocalDate? = done[m.key]?.let { LocalDate.ofEpochDay(it) }

    val firstHire: LocalDate? get() = firstHireEpochDay?.let { LocalDate.ofEpochDay(it) }
    val terminatedOn: LocalDate? get() = terminatedEpochDay?.let { LocalDate.ofEpochDay(it) }
    val isTerminated: Boolean get() = terminatedEpochDay != null

    fun status(m: Milestone, today: LocalDate): Status {
        if (done.containsKey(m.key)) return Status.DONE
        if (isTerminated) return Status.CLOSED
        val due = due(m)
        return when {
            due.isBefore(today) -> Status.OVERDUE
            !due.isAfter(today.plusDays(DUE_SOON_DAYS)) -> Status.DUE_SOON
            else -> Status.UPCOMING
        }
    }

    fun with(status: Status, today: LocalDate): List<Milestone> =
        Milestone.entries.filter { status(it, today) == status }

    val isComplete: Boolean get() = Milestone.entries.all { done.containsKey(it.key) }

    val departmentOrNone: String get() = department.ifBlank { "No department" }
    val managerOrNone: String get() = manager.ifBlank { "No manager listed" }
}

/** One open or closed item: a hire and one of their milestones. */
data class Item(val hire: Hire, val milestone: Milestone) {
    val due: LocalDate get() = hire.due(milestone)
    fun daysOverdue(today: LocalDate): Long = ChronoUnit.DAYS.between(due, today)
    fun daysUntil(today: LocalDate): Long = ChronoUnit.DAYS.between(today, due)
}

/** Counts across any set of hires. */
data class Tally(val hires: Int, val done: Int, val overdue: Int, val dueSoon: Int, val upcoming: Int, val terminated: Int = 0) {
    /** Still employed. */
    val active: Int get() = hires - terminated

    /** Of everything that has come due (or was turned in early), how much is in. Null when nothing has come due. */
    val completionPercent: Int?
        get() = (done + overdue).takeIf { it > 0 }?.let { Math.round(done * 100f / it) }

    companion object {
        fun of(hires: Collection<Hire>, today: LocalDate, only: Milestone? = null): Tally {
            var done = 0; var overdue = 0; var soon = 0; var upcoming = 0
            for (h in hires) for (m in Milestone.entries) {
                if (only != null && m != only) continue
                when (h.status(m, today)) {
                    Status.DONE -> done++
                    Status.OVERDUE -> overdue++
                    Status.DUE_SOON -> soon++
                    Status.UPCOMING -> upcoming++
                    Status.CLOSED -> {}
                }
            }
            return Tally(hires.size, done, overdue, soon, upcoming, hires.count { it.isTerminated })
        }
    }
}

object CheckIns {
    /** Overdue items, the longest-waiting first. */
    fun overdue(hires: Collection<Hire>, today: LocalDate): List<Item> =
        hires.flatMap { h -> h.with(Status.OVERDUE, today).map { Item(h, it) } }
            .sortedWith(compareBy({ it.due }, { it.hire.name.lowercase() }))

    /** Open items due from today through [days] days out, soonest first. */
    fun comingDue(hires: Collection<Hire>, today: LocalDate, days: Long): List<Item> =
        hires.flatMap { h -> Milestone.entries.map { Item(h, it) } }
            .filter { !it.hire.isTerminated && !it.hire.done.containsKey(it.milestone.key) && !it.due.isBefore(today) && !it.due.isAfter(today.plusDays(days)) }
            .sortedWith(compareBy({ it.due }, { it.hire.name.lowercase() }))

    /** Hires grouped under a heading, headings A to Z with the blank one last; within one, those still employed first, by start date. */
    fun group(hires: Collection<Hire>, byManager: Boolean): List<Pair<String, List<Hire>>> =
        hires.groupBy { if (byManager) it.managerOrNone else it.departmentOrNone }
            .map { (k, v) -> k to v.sortedWith(compareBy({ it.isTerminated }, { it.startEpochDay }, { it.name.lowercase() })) }
            .sortedWith(compareBy({ it.first.startsWith("No ") }, { it.first.lowercase() }))
}
