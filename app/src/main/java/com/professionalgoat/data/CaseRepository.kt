package com.professionalgoat.data

import android.content.Context
import com.professionalgoat.cases.Case
import com.professionalgoat.cases.Duty
import com.professionalgoat.cases.Entry
import com.professionalgoat.cases.Kind
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Injury cases and leaves of absence, as one sealed file in the app's private
 * storage ([SafeFile]). People are held under placeholders only; see [Case].
 */
class CaseRepository(context: Context) {

    private val app = context.applicationContext
    private val store = SafeFile(File(context.filesDir, FILE))

    fun load(): List<Case> = store.load(::parse) ?: emptyList()

    /** Adds [case], or replaces the one with its id. */
    fun save(case: Case) {
        val all = load()
        write(if (all.any { it.id == case.id }) all.map { if (it.id == case.id) case else it } else all + case)
    }

    fun delete(id: String) = write(load().filterNot { it.id == id })

    private fun write(cases: List<Case>) {
        store.write(toJson(cases))
        Backup.saveOutside(app)
    }

    companion object {
        const val FILE = "cases.json"

        fun toJson(cases: List<Case>): String {
            val array = JSONArray()
            for (c in cases) {
                val timeline = JSONArray()
                c.timeline.forEach { timeline.put(JSONObject().put("day", it.epochDay).put("text", it.text)) }
                array.put(
                    JSONObject()
                        .put("id", c.id).put("kind", c.kind.key).put("person", c.person).put("unit", c.unit)
                        .put("start", c.startEpochDay).put("what", c.what)
                        .put("closed", c.closedEpochDay ?: JSONObject.NULL)
                        .put("timeline", timeline).put("updated", c.updatedEpochDay)
                        .put("treatment", c.treatment ?: JSONObject.NULL)
                        .put("lostTime", c.lostTime ?: JSONObject.NULL)
                        .put("lostDays", c.lostDays ?: JSONObject.NULL)
                        .put("duty", c.duty?.key ?: JSONObject.NULL)
                        .put("restrictions", c.restrictions).put("assignment", c.assignment)
                        .put("nextVisit", c.nextVisitEpochDay ?: JSONObject.NULL)
                        .put("expectedReturn", c.expectedReturnEpochDay ?: JSONObject.NULL)
                        .put("intermittent", c.intermittent ?: JSONObject.NULL),
                )
            }
            return array.toString()
        }

        fun parse(text: String): List<Case> {
            val array = JSONArray(text)
            return (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                fun long(k: String) = if (o.isNull(k)) null else o.getLong(k)
                fun bool(k: String) = if (o.isNull(k)) null else o.getBoolean(k)
                val t = o.optJSONArray("timeline") ?: JSONArray()
                Case(
                    id = o.getString("id"),
                    kind = Kind.of(o.optString("kind")),
                    person = o.getString("person"),
                    unit = o.optString("unit"),
                    startEpochDay = o.getLong("start"),
                    what = o.optString("what"),
                    closedEpochDay = long("closed"),
                    timeline = (0 until t.length()).map { j -> t.getJSONObject(j).let { Entry(it.getLong("day"), it.optString("text")) } },
                    updatedEpochDay = long("updated") ?: o.getLong("start"),
                    treatment = bool("treatment"),
                    lostTime = bool("lostTime"),
                    lostDays = if (o.isNull("lostDays")) null else o.getInt("lostDays"),
                    duty = Duty.of(if (o.isNull("duty")) null else o.optString("duty")),
                    restrictions = o.optString("restrictions"),
                    assignment = o.optString("assignment"),
                    nextVisitEpochDay = long("nextVisit"),
                    expectedReturnEpochDay = long("expectedReturn"),
                    intermittent = bool("intermittent"),
                )
            }
        }
    }
}
