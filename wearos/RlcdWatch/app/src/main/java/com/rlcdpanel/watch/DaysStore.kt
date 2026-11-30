package com.rlcdpanel.watch

import android.content.Context
import com.rlcdpanel.watch.protocol.DaysRow
import com.rlcdpanel.watch.protocol.YearOverview
import java.io.File
import java.io.IOException

/** Local store of the received `DAYS` rows with their dates, for the year overview. An unreadable or bad file counts as empty. */
object DaysStore {
    const val FILE = "days_store.txt"

    fun load(context: Context): List<DaysRow> = loadFrom(context.filesDir)

    /** Joins [received] to the stored rows (the newer row of a date wins) and returns all stored rows. */
    fun add(context: Context, received: List<DaysRow>): List<DaysRow> = addTo(context.filesDir, received)

    @Synchronized
    fun loadFrom(dir: File): List<DaysRow> {
        val file = File(dir, FILE)
        return try {
            if (file.isFile) YearOverview.decode(file.readLines()) else emptyList()
        } catch (e: IOException) {
            emptyList()
        }
    }

    /** A failed write keeps the old file valid; the returned rows are the merged rows either way. */
    @Synchronized
    fun addTo(dir: File, received: List<DaysRow>): List<DaysRow> {
        val merged = YearOverview.merge(loadFrom(dir), received)
        val tmp = File(dir, "$FILE.tmp")
        try {
            tmp.writeText(YearOverview.encode(merged).joinToString("\n") + "\n")
            if (!tmp.renameTo(File(dir, FILE))) tmp.delete()
        } catch (e: IOException) {
            tmp.delete()
        }
        return merged
    }
}
