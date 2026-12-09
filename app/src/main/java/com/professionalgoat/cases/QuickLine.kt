package com.professionalgoat.cases

import com.professionalgoat.checkins.HireImport
import java.time.LocalDate
import java.util.UUID

/**
 * Reads one line typed in a hurry and works out what it says about a case.
 *
 *     maple lantern ICU back strain 12/3, saw dr, light duty, no lifting over 10, next dr 12/17
 *     maple lantern cleared full duty 12/20
 *     river stone FMLA starts 12/8, back 1/19
 *
 * The line opens with the person's placeholder. The rest is taken a clause at
 * a time (commas, semicolons and full stops divide them) and each clause is
 * matched against what an injury case or a leave can hold. Whatever was typed
 * is also kept word for word in the case's timeline, so a wrong guess loses
 * nothing. Pure: no Android, no clock but the one passed in.
 */
object QuickLine {

    /** What a line was understood to say. Null means the line did not mention it. */
    data class Reading(
        val line: String,
        val person: String,
        /** True when [person] was recognised as someone already tracked. */
        val known: Boolean,
        val kind: Kind?,
        val unit: String? = null,
        val what: String? = null,
        val start: LocalDate? = null,
        val closed: LocalDate? = null,
        val treatment: Boolean? = null,
        val lostTime: Boolean? = null,
        val lostDays: Int? = null,
        val duty: Duty? = null,
        val restrictions: String? = null,
        val assignment: String? = null,
        val nextVisit: LocalDate? = null,
        val expectedReturn: LocalDate? = null,
        val intermittent: Boolean? = null,
    )

    private val MONTH = "(?:jan|feb|mar|apr|may|jun|jul|aug|sep|sept|oct|nov|dec)[a-z]*\\.?"
    private val DATE = Regex(
        "\\b(?:\\d{4}-\\d{1,2}-\\d{1,2}|\\d{1,2}[/.-]\\d{1,2}(?:[/.-]\\d{2,4})?|$MONTH \\d{1,2}(?:st|nd|rd|th)?(?:,? \\d{4})?|\\d{1,2}(?:st|nd|rd|th)? $MONTH(?: \\d{4})?|today|yesterday|tomorrow)(?![\\w/])",
        RegexOption.IGNORE_CASE,
    )

    private fun has(text: String, pattern: String) = Regex(pattern, RegexOption.IGNORE_CASE).containsMatchIn(text)

    private const val LEAVE_WORDS =
        "\\b(fmla|loa|leave|maternity|paternity|parental|bonding|bereavement|military|jury|sabbatical|intermittent|continuous|short[- ]term disability|std|ltd|ada accommodation)\\b"
    private const val INJURY_WORDS =
        "\\b(injur\\w*|strain\\w*|sprain\\w*|fell|fall|slip\\w*|trip(ped)?|cut|lacerat\\w*|needle\\w*|stick|burn\\w*|bruis\\w*|fractur\\w*|bit(e|ten)?|exposure|splash|" +
            "incident|accident|hurt|pain|twist\\w*|pulled|struck|hit|assault\\w*|light duty|full duty|modified duty|restrict\\w*|work release|released|cleared|" +
            "workers'? ?comp|wc|w/c|first aid|urgent care|occ(upational)? health|lost time|doi|mmi)\\b"

    private val LEAVE_TYPES = listOf(
        "fmla" to "FMLA", "maternity" to "Maternity", "paternity" to "Paternity", "parental" to "Parental", "bonding" to "Bonding",
        "bereavement" to "Bereavement", "military" to "Military", "jury" to "Jury duty", "short[- ]term disability|\\bstd\\b" to "Short-term disability",
        "\\bltd\\b|long[- ]term disability" to "Long-term disability", "workers'? ?comp|\\bwc\\b|w/c" to "Workers' comp", "\\bada\\b" to "ADA",
        "medical" to "Medical", "personal" to "Personal", "unpaid" to "Unpaid", "educational?" to "Educational",
    )

    /**
     * @param cases what is already tracked: a line that opens with one of their placeholders belongs to that person.
     * @param units departments and units already known (from the hire list and earlier cases), to tell a unit from a description.
     */
    fun read(raw: String, today: LocalDate, cases: List<Case> = emptyList(), units: Collection<String> = emptyList()): Reading? {
        val line = raw.trim().replace(Regex("\\s+"), " ")
        if (line.isEmpty()) return null

        // ---- who
        val (person, known, rest0) = who(line, cases)
        if (person.isBlank()) return null
        var rest = rest0.trim().trimStart(':', '-', ',', ' ')

        // ---- what kind
        val open = cases.filter { it.isOpen && Cases.samePerson(it.person, person) }
        val leaveScore = Regex(LEAVE_WORDS, RegexOption.IGNORE_CASE).findAll(rest).count()
        val injuryScore = Regex(INJURY_WORDS, RegexOption.IGNORE_CASE).findAll(rest).count()
        val kind = when {
            leaveScore > injuryScore -> Kind.LEAVE
            injuryScore > leaveScore -> Kind.INJURY
            open.size == 1 -> open[0].kind
            open.isNotEmpty() -> open.maxBy { it.updatedEpochDay }.kind
            leaveScore > 0 -> Kind.LEAVE
            else -> null
        }
        val existing = open.filter { kind == null || it.kind == kind }.maxByOrNull { it.updatedEpochDay }

        // ---- the unit, when the line names one straight after the person
        var unit: String? = null
        Regex("^(?:unit|dept\\.?|department)[: ]+([\\w&/' -]{1,30}?)(?=[,;.]|$| (?:on|with|for) )", RegexOption.IGNORE_CASE).find(rest)?.let {
            unit = it.groupValues[1].trim(); rest = rest.removeRange(it.range).trim().trimStart(',', ';', ' ')
        }
        if (unit == null && existing == null) {
            val knownUnit = units.filter { it.isNotBlank() }.sortedByDescending { it.length }
                .firstOrNull { rest.startsWith(it, ignoreCase = true) && (rest.length == it.length || !rest[it.length].isLetterOrDigit()) }
            val caps = Regex("^([A-Z][A-Z0-9&/-]{1,7})(?=[ ,;.]|$)").find(rest)?.groupValues?.get(1)
                ?.takeIf { !has(it, "^(FMLA|LOA|ADA|STD|LTD|WC|ER|ED|DR|MD|PT|OT|RTW|DOI|MMI)$") }
            (knownUnit ?: caps)?.let { u ->
                unit = if (knownUnit != null) units.first { it.equals(knownUnit, ignoreCase = true) } else u
                rest = rest.drop(u.length).trim().trimStart(',', ';', ' ')
            }
        }

        // ---- clause by clause
        var r = Reading(line = line, person = person, known = known, kind = kind, unit = unit)
        val what = mutableListOf<String>()
        val restrictions = mutableListOf<String>()
        for (clause in clauses(rest)) {
            val dates = DATE.findAll(clause).mapNotNull { date(it.value, today) }.toList()
            val bare = DATE.replace(clause, " ").replace(Regex("\\b(on|at|by|as of)\\s*$", RegexOption.IGNORE_CASE), "").replace(Regex("\\s+"), " ").trim()
            var used = false
            if (kind == Kind.LEAVE) {
                LEAVE_TYPES.firstOrNull { has(clause, it.first) }?.let { if (r.what == null) r = r.copy(what = it.second); used = true }
                if (has(clause, "\\bintermittent\\b")) { r = r.copy(intermittent = true); used = true }
                if (has(clause, "\\bcontinuous\\b")) { r = r.copy(intermittent = false); used = true }
                val returned = has(clause, "\\b(returned|came back|is back|back at work|back to work|rtw'?d|ended|closed)\\b")
                val returning = has(clause, "\\b(back|returns?|returning|rtw|expected|through|thru|until|till|ends?|ending|extended|extension)\\b")
                val starting = has(clause, "\\b(starts?|started|starting|begins?|began|beginning|from|out|effective|leaves?)\\b")
                when {
                    dates.size >= 2 && !returned -> { r = r.copy(start = dates[0], expectedReturn = dates[1]); used = true }
                    returned -> { r = r.copy(closed = dates.firstOrNull() ?: today); used = true }
                    returning && dates.isNotEmpty() -> { r = r.copy(expectedReturn = dates[0]); used = true }
                    starting && dates.isNotEmpty() -> { r = r.copy(start = dates[0]); used = true }
                    dates.isNotEmpty() && r.start == null && existing == null -> { r = r.copy(start = dates[0]); used = true }
                    dates.isNotEmpty() && existing != null -> { r = r.copy(expectedReturn = dates[0]); used = true }
                }
            } else {
                // The order matters: "cleared full duty" closes the case and is also a full-duty release.
                if (has(clause, "\\b(cleared|case closed|closed|resolved|discharged|mmi|released (to|back to) full|no further (treatment|visits))\\b")) {
                    r = r.copy(closed = dates.firstOrNull() ?: today); used = true
                    if (r.duty == null && !has(clause, "light|modified|restrict")) r = r.copy(duty = Duty.FULL)
                }
                if (has(clause, "\\b(light|modified|restricted|limited|transitional)[- ]duty\\b")) { r = r.copy(duty = Duty.LIGHT); used = true }
                else if (has(clause, "\\bfull[- ]duty\\b|\\bno restrictions\\b")) { r = r.copy(duty = Duty.FULL); used = true }
                else if (has(clause, "\\b(off work|no work|out of work|taken off( work)?|not working|cannot work|can't work)\\b")) { r = r.copy(duty = Duty.OFF, lostTime = true); used = true }

                if (has(clause, "\\b(no|not|declined|refused|denied|without)\\b.{0,12}\\b(treatment|medical|doctor|dr)\\b|\\bfirst aid only\\b")) { r = r.copy(treatment = false); used = true }
                else if (has(clause, "\\b(saw|seen|sent|went|taken|treated|treatment|x-?rays?|mri|stitches|sutures|er|ed|urgent care|clinic|hospital|occ(upational)? health|medical)\\b") &&
                    !has(clause, "\\b(next|follow|f/u|appt|appointment|recheck)\\b")) { r = r.copy(treatment = true); used = true }

                if (has(clause, "\\bno (lost|missed) (time|days|work)\\b|\\bno time (lost|off)\\b")) { r = r.copy(lostTime = false); used = true }
                else Regex("\\b(?:lost|missed|off(?: work)?(?: for)?|out(?: for)?)\\s+(\\d{1,3})\\s*(?:days?|shifts?)\\b|\\b(\\d{1,3})\\s*(?:days?|shifts?)\\s+(?:lost|missed|off|out)\\b", RegexOption.IGNORE_CASE)
                    .find(clause)?.let { m -> r = r.copy(lostTime = true, lostDays = (m.groupValues[1] + m.groupValues[2]).toIntOrNull()); used = true }
                    ?: if (has(clause, "\\blost time\\b")) { r = r.copy(lostTime = true); used = true } else Unit

                if (has(clause, "\\b(next|follow[- ]?up|f/u|appt|appointment|recheck|re-check)\\b") && dates.isNotEmpty()) { r = r.copy(nextVisit = dates.last()); used = true }
                else if (has(clause, "\\b(dr|doctor|md|ortho|pt|specialist|visit)\\b") && dates.isNotEmpty() && !dates.last().isBefore(today) && r.closed == null) {
                    r = r.copy(nextVisit = dates.last()); used = true
                }

                if (has(clause, "\\b(assigned|assignment|reassigned|temp(orary)? (duty|work|job|role)|working (in|at|as|the)|moved to|placed (in|at)|covering|desk work|clerical|front desk|screener|sitter)\\b")) {
                    r = r.copy(assignment = bare.replace(Regex("^.*?\\b(assignment|assigned( to)?|reassigned( to)?|moved to|placed (in|at))[: ]+", RegexOption.IGNORE_CASE), "").ifBlank { bare }); used = true
                } else if (has(clause, "\\b(restrict\\w*|no (lifting|bending|standing|pushing|pulling|reaching|climbing|squatting|kneeling|twisting|driving|patient|overhead|repetitive|use of|weight)|" +
                        "lift(ing)? (limit|max|under|no more|up to)|\\d+ ?(lbs?|pounds)|seated|sit[- ]down|sedentary|one[- ]hand(ed)?|limited (use|standing|walking)|splint|brace|boot|crutches|sling)\\b") &&
                    !has(clause, "\\bno restrictions\\b")) {
                    restrictions += bare.replace(Regex("^restrictions?[: ]*", RegexOption.IGNORE_CASE), "").ifBlank { bare }; used = true
                }

                if (!used && dates.isNotEmpty() && existing == null && r.start == null) { r = r.copy(start = dates[0]) }
                else if (has(clause, "\\b(doi|happened|occurred|injured on|date of (injury|incident))\\b") && dates.isNotEmpty()) { r = r.copy(start = dates[0]); used = true }
            }
            // What is left of a clause that matched nothing describes the case itself, but only when the case is new.
            if (!used && bare.isNotBlank() && existing == null) what += bare
        }
        if (restrictions.isNotEmpty()) r = r.copy(restrictions = restrictions.joinToString("; "))
        if (r.what == null && what.isNotEmpty()) r = r.copy(what = what.joinToString(", ").replaceFirstChar { it.uppercase() })
        return r
    }

    /** The placeholder a line opens with, whether it is already tracked, and the rest of the line. */
    private fun who(line: String, cases: List<Case>): Triple<String, Boolean, String> {
        // Someone already tracked: the longest of their placeholders that the line opens with.
        val knownPerson = cases.map { it.person }.distinctBy { Cases.key(it) }.sortedByDescending { it.length }.firstOrNull { p ->
            val k = Cases.key(p)
            val head = Cases.key(line.take(p.length + 4)).take(k.length)
            head == k && (Cases.key(line).length == k.length || !Cases.key(line)[k.length].isLetterOrDigit())
        }
        if (knownPerson != null) {
            // Step over the placeholder's words however they were spaced.
            var i = 0
            for (w in Cases.key(knownPerson).split(' ')) { while (i < line.length && line[i] == ' ') i++; i += w.length }
            return Triple(knownPerson, true, line.drop(i))
        }
        // Marked off by the user: "maple lantern: ...", "maple lantern - ...".
        Regex("^([^:,;]{2,40}?)\\s*(?::| - | – | — )\\s*(.*)$").find(line)?.let { m ->
            val p = m.groupValues[1].trim()
            if (p.split(' ').size <= 4 && !DATE.containsMatchIn(p)) return Triple(Cases.tidy(p), false, m.groupValues[2])
        }
        // Otherwise the first two words, or one when the second already belongs to the note.
        val words = line.split(' ')
        fun plain(w: String) = w.matches(Regex("[A-Za-z][A-Za-z'’-]*")) && !isNoteWord(w)
        val first = words[0].trimEnd(',', ';')
        if (!first.matches(Regex("[A-Za-z0-9][\\w'’#-]*"))) return Triple("", false, line)
        val two = words.size >= 2 && !words[0].endsWith(",") && plain(words[1].trimEnd(',', ';')) && plain(first) &&
            !words[1].trimEnd(',', ';').let { it.length in 2..7 && it == it.uppercase() } &&
            // "Falcon twisted ankle": a capital then a small letter is a one-word placeholder and the start of the note.
            !(first[0].isUpperCase() && words[1][0].isLowerCase())
        val n = if (two) 2 else 1
        return Triple(Cases.tidy(words.take(n).joinToString(" ") { it.trimEnd(',', ';') }), false, words.drop(n).joinToString(" "))
    }

    private fun isNoteWord(w: String) = has(w, "^(" +
        "fmla|loa|leave|starts?|started|back|returns?|returned|cleared|light|full|duty|saw|seen|dr|doctor|next|no|not|off|out|on|in|at|to|the|a|an|is|was|" +
        "injury|injured|strain|sprain|fell|fall|slip|slipped|cut|burn|needle|needlestick|incident|accident|restrictions?|assigned|treatment|" +
        "medical|maternity|paternity|personal|military|bereavement|intermittent|continuous|unit|dept|department|update|closed|extended)$")

    /** Commas, semicolons and sentence ends divide a line; a comma inside a date ("Dec 3, 2026") does not. */
    private fun clauses(text: String): List<String> {
        var guarded = Regex("($MONTH \\d{1,2}(?:st|nd|rd|th)?), (\\d{4})", RegexOption.IGNORE_CASE).replace(text) { "${it.groupValues[1]}\u0001 ${it.groupValues[2]}" }
        // A dash between two dates is a range, not a break: "11/2 - 1/25".
        guarded = Regex("(${DATE.pattern})\\s*[-–—]\\s*(?=${DATE.pattern})", RegexOption.IGNORE_CASE).replace(guarded) { "${it.groupValues[1]} to " }
        return guarded.split(Regex("[,;]|\\.(?=\\s|$)| - | – | — | and then | then ")).map { it.replace("\u0001", ",").trim() }.filter { it.isNotEmpty() }
    }

    private fun date(text: String, today: LocalDate): LocalDate? = when (text.lowercase()) {
        "today" -> today
        "yesterday" -> today.minusDays(1)
        "tomorrow" -> today.plusDays(1)
        else -> HireImport.parseDate(text.replace(Regex("(?<=[a-z])\\.", RegexOption.IGNORE_CASE), ""), today)
    }

    /**
     * The case as it stands once [r] is taken in: [existing] brought up to
     * date, or a new case when there is none. The line itself joins the
     * timeline either way.
     */
    fun apply(r: Reading, existing: Case?, today: LocalDate, kindIfNew: Kind = r.kind ?: Kind.INJURY): Case {
        val day = today.toEpochDay()
        val entry = Entry(day, r.line)
        if (existing == null) {
            return Case(
                id = UUID.randomUUID().toString(),
                kind = kindIfNew,
                person = Cases.tidy(r.person),
                unit = r.unit.orEmpty(),
                startEpochDay = (r.start ?: today).toEpochDay(),
                what = r.what.orEmpty(),
                closedEpochDay = r.closed?.toEpochDay(),
                timeline = listOf(entry),
                updatedEpochDay = day,
                treatment = r.treatment,
                lostTime = r.lostTime ?: if (r.lostDays != null) true else null,
                lostDays = r.lostDays,
                duty = r.duty,
                restrictions = r.restrictions.orEmpty(),
                assignment = r.assignment.orEmpty(),
                nextVisitEpochDay = r.nextVisit?.toEpochDay(),
                expectedReturnEpochDay = r.expectedReturn?.toEpochDay(),
                intermittent = r.intermittent,
            )
        }
        val closing = r.closed != null
        return existing.copy(
            unit = r.unit ?: existing.unit,
            startEpochDay = r.start?.toEpochDay() ?: existing.startEpochDay,
            what = existing.what.ifBlank { r.what.orEmpty() },
            closedEpochDay = r.closed?.toEpochDay() ?: existing.closedEpochDay,
            timeline = existing.timeline + entry,
            updatedEpochDay = day,
            treatment = r.treatment ?: existing.treatment,
            lostTime = r.lostTime ?: existing.lostTime,
            lostDays = r.lostDays ?: existing.lostDays,
            duty = r.duty ?: existing.duty,
            // A new set of restrictions replaces the old; a full-duty release ends them.
            restrictions = r.restrictions ?: if (r.duty == Duty.FULL) "" else existing.restrictions,
            assignment = r.assignment ?: if (r.duty == Duty.FULL) "" else existing.assignment,
            // A visit that has happened is no longer the next one.
            nextVisitEpochDay = r.nextVisit?.toEpochDay() ?: if (closing) null else existing.nextVisitEpochDay,
            expectedReturnEpochDay = r.expectedReturn?.toEpochDay() ?: existing.expectedReturnEpochDay,
            intermittent = r.intermittent ?: existing.intermittent,
        )
    }

    /** The open case a reading belongs to, if any: the same person, and the same kind when the line showed one. */
    fun target(r: Reading, cases: List<Case>): Case? =
        cases.filter { it.isOpen && Cases.samePerson(it.person, r.person) && (r.kind == null || it.kind == r.kind) }.maxByOrNull { it.updatedEpochDay }
}
