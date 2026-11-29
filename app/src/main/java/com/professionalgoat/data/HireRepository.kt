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

    private val file = File(context.filesDir, "hires.json")

    fun load(): List<Hire> {
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            (0 until array.length()).map { i ->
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
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Adds a parsed list. Someone already tracked (same name, same start day)
     * is not added twice; they only pick up a department, manager or address
     * the list has and they lacked. Returns how many were new.
     */
    fun addAll(parsed: List<ParsedHire>, markPastAsDone: Boolean, today: LocalDate): Int {
        val all = load().toMutableList()
        var added = 0
        for (p in parsed) {
            val at = all.indexOfFirst { it.name.equals(p.name, ignoreCase = true) && it.startEpochDay == p.start.toEpochDay() }
            if (at >= 0) {
                val h = all[at]
                all[at] = h.copy(
                    department = h.department.ifBlank { p.department },
                    manager = h.manager.ifBlank { p.manager },
                    managerEmail = h.managerEmail.ifBlank { p.managerEmail },
                )
                continue
            }
            val done = if (markPastAsDone) {
                Milestone.entries.filter { it.dueOn(p.start).isBefore(today) }.associate { it.key to it.dueOn(p.start).toEpochDay() }
            } else emptyMap()
            all += Hire(UUID.randomUUID().toString(), p.name, p.department, p.manager, p.managerEmail, p.start.toEpochDay(), done)
            added++
        }
        save(spreadManagerEmails(all))
        return added
    }

    fun setDone(id: String, milestone: Milestone, on: LocalDate?) {
        save(load().map {
            if (it.id != id) it
            else it.copy(done = if (on == null) it.done - milestone.key else it.done + (milestone.key to on.toEpochDay()))
        })
    }

    fun update(hire: Hire) = save(spreadManagerEmails(load().map { if (it.id == hire.id) hire else it }, prefer = hire))

    fun delete(id: String) = save(load().filterNot { it.id == id })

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
            )
        }
        // Write beside, then swap: a kill mid-write must not cost the whole list.
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(array.toString())
        if (!tmp.renameTo(file)) { file.writeText(array.toString()); tmp.delete() }
    }
}
