package com.professionalgoat.data

import android.content.Context
import com.professionalgoat.checkins.Hire
import com.professionalgoat.checkins.Milestone
import com.professionalgoat.checkins.ParsedHire
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** New hires and their check-ins as a small JSON file in the app's private files dir. On-device only. */
class HireRepository(context: Context) {

    private val app = context.applicationContext
    private val store = SafeFile(File(context.filesDir, "hires.json"))

    /** The roster. A file that will not read is set aside and the last good copy used: see [SafeFile]. */
    fun load(): List<Hire> = store.load(::parse) ?: emptyList()

    private fun parse(text: String): List<Hire> {
        run {
            val array = JSONArray(text)
            return (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                val doneObj = o.optJSONObject("done") ?: JSONObject()
                Hire(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    department = o.optString("department"),
                    manager = o.optString("manager"),
                    managerEmail = o.optString("managerEmail"),
                    startEpochDay = o.getLong("start"),
                    done = doneObj.keys().asSequence().associateWith { doneObj.getLong(it) },
                    rehire = o.optBoolean("rehire", false),
                    firstHireEpochDay = if (o.isNull("firstHire")) null else o.getLong("firstHire"),
                    terminatedEpochDay = if (o.isNull("terminated")) null else o.getLong("terminated"),
                )
            }
        }
    }

    /**
     * Adds a parsed list, and brings people already tracked up to date with
     * it, so the same export can be pasted every week. Returns how many were
     * new.
     *
     * - Same name and same start day: not added twice. They take the sheet's
     *   department (it decides who gets their list) and its termination date,
     *   and pick up a manager or address they lacked.
     * - Same name, and the sheet now shows a New Hire Date after the start we
     *   hold: they left and came back. Their check-ins start over from the new
     *   date, marked as a rehire, and an old termination no longer applies.
     */
    fun addAll(parsed: List<ParsedHire>, markPastAsDone: Boolean, today: LocalDate): Int {
        val all = load().toMutableList()
        var added = 0
        repaired = 0
        for (p in parsed) {
            val start = p.start.toEpochDay()
            val same = all.indexOfFirst { it.name.equals(p.name, ignoreCase = true) && it.startEpochDay == start }
            // Someone saved earlier from the same row read the wrong way round: their surname or
            // given name went in as the department. Same start day, and their name plus their
            // "department" are exactly this person's name. Put right in place, keeping what was
            // marked received.
            val misread = if (same >= 0) -1 else all.indexOfFirst { h ->
                h.startEpochDay == start && h.department.isNotBlank() &&
                    words("${h.name} ${h.department}") == words(p.name) && !h.name.equals(p.name, ignoreCase = true)
            }
            if (misread >= 0) {
                val h = all[misread]
                all[misread] = h.copy(
                    name = p.name,
                    department = p.department,
                    // The real department had been pushed along into the manager field.
                    manager = if (h.manager.equals(p.department, ignoreCase = true)) p.manager else h.manager.ifBlank { p.manager },
                    managerEmail = h.managerEmail.ifBlank { p.managerEmail },
                    rehire = h.rehire || p.rehire,
                    firstHireEpochDay = h.firstHireEpochDay ?: p.originalHire?.toEpochDay(),
                    terminatedEpochDay = p.terminated?.toEpochDay() ?: h.terminatedEpochDay,
                )
                repaired++
                continue
            }
            val cameBack = if (same < 0 && p.rehire) {
                all.indexOfFirst { it.name.equals(p.name, ignoreCase = true) && it.startEpochDay < start }
            } else -1
            if (same >= 0) {
                val h = all[same]
                all[same] = h.copy(
                    department = p.department.ifBlank { h.department },
                    manager = h.manager.ifBlank { p.manager },
                    managerEmail = h.managerEmail.ifBlank { p.managerEmail },
                    rehire = h.rehire || p.rehire,
                    firstHireEpochDay = h.firstHireEpochDay ?: p.originalHire?.toEpochDay(),
                    // The sheet is the record for who has left; a blank cell does not undo a mark made in the app.
                    terminatedEpochDay = p.terminated?.toEpochDay() ?: h.terminatedEpochDay,
                )
                continue
            }
            if (cameBack >= 0) {
                val h = all[cameBack]
                all[cameBack] = h.copy(
                    department = p.department.ifBlank { h.department },
                    startEpochDay = start,
                    done = emptyMap(),
                    rehire = true,
                    firstHireEpochDay = h.firstHireEpochDay ?: p.originalHire?.toEpochDay() ?: h.startEpochDay,
                    terminatedEpochDay = p.terminated?.toEpochDay(),
                )
                continue
            }
            val done = if (markPastAsDone) {
                Milestone.entries.filter { it.dueOn(p.start).isBefore(today) }.associate { it.key to it.dueOn(p.start).toEpochDay() }
            } else emptyMap()
            all += Hire(
                UUID.randomUUID().toString(), p.name, p.department, p.manager, p.managerEmail, start, done,
                rehire = p.rehire, firstHireEpochDay = p.originalHire?.toEpochDay(), terminatedEpochDay = p.terminated?.toEpochDay(),
            )
            added++
        }
        save(spreadManagerEmails(all))
        return added
    }

    /** How many entries the last [addAll] put right in place (see there). */
    var repaired: Int = 0
        private set

    /** The words of a name, lower-cased and sorted: "Okafor Dana" and "Dana Okafor" are the same words. */
    private fun words(s: String): List<String> = s.lowercase().split(Regex("[\\s,]+")).filter { it.isNotBlank() }.sorted()

    fun setDone(id: String, milestone: Milestone, on: LocalDate?) {
        save(load().map {
            if (it.id != id) it
            else it.copy(done = if (on == null) it.done - milestone.key else it.done + (milestone.key to on.toEpochDay()))
        })
    }

    fun update(hire: Hire) = save(spreadManagerEmails(load().map { if (it.id == hire.id) hire else it }, prefer = hire))

    fun delete(id: String) = save(load().filterNot { it.id == id })

    /** Marks someone as having left on [on], or as back on the books when [on] is null. */
    fun setTerminated(id: String, on: LocalDate?) {
        save(load().map { if (it.id == id) it.copy(terminatedEpochDay = on?.toEpochDay()) else it })
    }

    // ------------------------------------------------- who gets each department's list

    /** The person a department's tracker goes to. Either part may be blank. */
    data class Contact(val name: String, val email: String)

    private val contactsStore = SafeFile(File(context.filesDir, "department-contacts.json"))

    fun contacts(): Map<String, Contact> = contactsStore.load { text ->
        val o = JSONObject(text)
        o.keys().asSequence().associateWith { k -> o.getJSONObject(k).let { Contact(it.optString("name"), it.optString("email")) } }
    } ?: emptyMap()

    /** Looked up without regard to case or stray spaces, as department names arrive from a spreadsheet. */
    fun contact(department: String): Contact? = contacts()[contactKey(department)]

    fun setContact(department: String, name: String, email: String) {
        val o = JSONObject()
        (contacts() + (contactKey(department) to Contact(name.trim(), email.trim()))).forEach { (k, c) ->
            o.put(k, JSONObject().put("name", c.name).put("email", c.email))
        }
        contactsStore.write(o.toString())
        Backup.saveOutside(app)
    }

    private fun contactKey(department: String) = department.trim().lowercase().replace(Regex("\\s+"), " ")

    /** Sets one manager's address on every hire of theirs. */
    fun setManagerEmail(manager: String, email: String) {
        save(load().map { if (it.manager.equals(manager, ignoreCase = true)) it.copy(managerEmail = email.trim()) else it })
    }

    /** Hires whose year is finished and fully turned in. */
    fun removeCompleted(): Int {
        val all = load()
        val keep = all.filterNot { it.isComplete }
        save(keep)
        return all.size - keep.size
    }

    /** A manager has one address: the edited hire's if given, else whichever of their hires has one. */
    private fun spreadManagerEmails(hires: List<Hire>, prefer: Hire? = null): List<Hire> {
        val known = mutableMapOf<String, String>()
        hires.forEach { if (it.manager.isNotBlank() && it.managerEmail.isNotBlank()) known.putIfAbsent(it.manager.lowercase(), it.managerEmail) }
        prefer?.let { if (it.manager.isNotBlank() && it.managerEmail.isNotBlank()) known[it.manager.lowercase()] = it.managerEmail }
        return hires.map { h -> known[h.manager.lowercase()]?.let { h.copy(managerEmail = it) } ?: h }
    }

    private fun save(hires: List<Hire>) {
        val array = JSONArray()
        hires.forEach { h ->
            val done = JSONObject()
            h.done.forEach { (k, v) -> done.put(k, v) }
            array.put(
                JSONObject()
                    .put("id", h.id)
                    .put("name", h.name)
                    .put("department", h.department)
                    .put("manager", h.manager)
                    .put("managerEmail", h.managerEmail)
                    .put("start", h.startEpochDay)
                    .put("done", done)
                    .put("rehire", h.rehire)
                    .put("firstHire", h.firstHireEpochDay ?: JSONObject.NULL)
                    .put("terminated", h.terminatedEpochDay ?: JSONObject.NULL)
            )
        }
        store.write(array.toString())
        Backup.saveOutside(app)
    }
}
