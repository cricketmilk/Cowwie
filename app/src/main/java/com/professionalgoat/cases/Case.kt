package com.professionalgoat.cases

import java.time.LocalDate

enum class Kind(val key: String, val label: String) {
    INJURY("injury", "Loss prevention"),
    LEAVE("leave", "Leave of absence");

    companion object {
        fun of(key: String): Kind = entries.firstOrNull { it.key == key } ?: INJURY
    }
}

/** The work release a doctor gave. */
enum class Duty(val key: String, val label: String) {
    LIGHT("light", "Light duty"),
    FULL("full", "Full duty"),
    OFF("off", "Off work");

    companion object {
        fun of(key: String?): Duty? = entries.firstOrNull { it.key == key }
    }
}

/** One thing that was typed about a case, and the day it was typed. */
data class Entry(val epochDay: Long, val text: String)

/**
 * An injury case or a leave of absence.
 *
 * [person] is a placeholder the user made up ("Maple Lantern"), never a name:
 * nothing here says who the case is about. The fields that only one kind uses
 * are simply left empty on the other.
 */
data class Case(
    val id: String,
    val kind: Kind,
    val person: String,
    val unit: String = "",
    /** Injury: the day it happened. Leave: the day it starts. */
    val startEpochDay: Long,
    /** Injury: what happened. Leave: the type of leave. */
    val what: String = "",
    /** The day the case ended: cleared by the doctor, or back at work. Null while open. */
    val closedEpochDay: Long? = null,
    /** Everything typed about it, oldest first. */
    val timeline: List<Entry> = emptyList(),
    val updatedEpochDay: Long = startEpochDay,

    // Injury
    val treatment: Boolean? = null,
    val lostTime: Boolean? = null,
    val lostDays: Int? = null,
    val duty: Duty? = null,
    val restrictions: String = "",
    val assignment: String = "",
    val nextVisitEpochDay: Long? = null,

    // Leave
    val expectedReturnEpochDay: Long? = null,
    val intermittent: Boolean? = null,
) {
    val isOpen: Boolean get() = closedEpochDay == null
    val start: LocalDate get() = LocalDate.ofEpochDay(startEpochDay)
    val closed: LocalDate? get() = closedEpochDay?.let(LocalDate::ofEpochDay)
    val nextVisit: LocalDate? get() = nextVisitEpochDay?.let(LocalDate::ofEpochDay)
    val expectedReturn: LocalDate? get() = expectedReturnEpochDay?.let(LocalDate::ofEpochDay)

    /** A few words on where the case stands. */
    fun status(today: LocalDate): String = when {
        !isOpen && kind == Kind.INJURY -> "Cleared"
        !isOpen -> "Returned"
        kind == Kind.LEAVE && start.isAfter(today) -> "Upcoming"
        kind == Kind.LEAVE -> "On leave"
        duty != null -> duty.label
        else -> "Open"
    }
}

/** Something about an open case that wants attention, and when. */
data class Attention(val case: Case, val what: String, val on: LocalDate?) {
    fun overdue(today: LocalDate): Boolean = on != null && on.isBefore(today)
}

object Cases {

    /** A case nobody has touched in this long is worth a look. */
    const val STALE_DAYS = 30L

    /** How far ahead a doctor visit or a return date starts to show. */
    const val SOON_DAYS = 7L

    /**
     * What needs the user across the open cases, most pressing first: doctor
     * visits and return dates that are close or have passed without an update,
     * and cases that have gone quiet.
     */
    fun attention(cases: List<Case>, today: LocalDate): List<Attention> {
        val out = mutableListOf<Attention>()
        for (c in cases.filter { it.isOpen }) {
            val soon = today.plusDays(SOON_DAYS)
            val visit = c.nextVisit
            val back = c.expectedReturn
            when {
                c.kind == Kind.INJURY && visit != null && !visit.isAfter(soon) ->
                    out += Attention(c, if (visit.isBefore(today)) "Doctor visit passed: what was the outcome?" else "Doctor visit", visit)
                c.kind == Kind.LEAVE && back != null && !back.isAfter(soon) ->
                    out += Attention(c, if (back.isBefore(today)) "Expected back: did they return?" else "Expected back", back)
                today.toEpochDay() - c.updatedEpochDay >= STALE_DAYS ->
                    out += Attention(c, "No update in ${today.toEpochDay() - c.updatedEpochDay} days", null)
            }
        }
        return out.sortedWith(compareBy({ it.on == null }, { it.on }, { it.case.person.lowercase() }))
    }

    /**
     * True when [person] looks like someone on the hire list rather than a
     * placeholder: the same words as one of [names], in either order.
     */
    fun looksLikeRealName(person: String, names: Collection<String>): Boolean {
        fun words(s: String) = s.lowercase().split(Regex("[^a-z]+")).filter { it.length > 1 }.sorted()
        val mine = words(person)
        if (mine.size < 2) return false
        return names.any { words(it) == mine }
    }

    /** "maple lantern" and " Maple  Lantern " are the same placeholder. */
    fun samePerson(a: String, b: String): Boolean = key(a) == key(b)

    fun key(person: String): String = person.trim().lowercase().replace(Regex("\\s+"), " ")

    /** Title case for a placeholder as it is shown and stored: "maple lantern" → "Maple Lantern". */
    fun tidy(person: String): String = person.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        .joinToString(" ") { w -> if (w.any { it.isUpperCase() }) w else w.replaceFirstChar { it.uppercase() } }
}
