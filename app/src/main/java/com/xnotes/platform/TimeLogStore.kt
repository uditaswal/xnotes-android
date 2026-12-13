package com.xnotes.platform

import android.content.Context
import android.util.AtomicFile
import com.xnotes.core.timelog.TimeEntry
import com.xnotes.core.timelog.TimeLog
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Keeps the time log as one small JSON file in the app's private storage, written atomically. */
class TimeLogStore(context: Context) {
    private val file = AtomicFile(File(context.filesDir, "time_log.json"))

    fun load(): TimeLog {
        if (!file.baseFile.exists()) return TimeLog()
        return runCatching {
            val arr = JSONArray(file.readFully().toString(Charsets.UTF_8))
            TimeLog((0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                TimeEntry(
                    o.getLong("id"), o.getString("matter"), o.getString("description"), o.getLong("start"),
                    if (o.isNull("end")) null else o.getLong("end"), o.optBoolean("billable", true),
                )
            })
        }.getOrDefault(TimeLog())
    }

    fun save(log: TimeLog) {
        val arr = JSONArray()
        for (e in log.entries) arr.put(JSONObject().apply {
            put("id", e.id); put("matter", e.matter); put("description", e.description)
            put("start", e.start); put("end", e.end ?: JSONObject.NULL); put("billable", e.billable)
        })
        val out = file.startWrite()
        try {
            out.write(arr.toString().toByteArray(Charsets.UTF_8))
            file.finishWrite(out)
        } catch (e: Exception) {
            file.failWrite(out)
        }
    }
}
