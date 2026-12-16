package bd.codecloud.cashbook

import android.content.Context
import androidx.room.*
import kotlinx.coroutines.flow.Flow
import java.text.SimpleDateFormat
import java.util.Locale

@Entity(tableName = "books")
data class Book(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val uuid: String = java.util.UUID.randomUUID().toString(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Entity(tableName = "entries", indices = [Index("bookId")])
data class Entry(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookId: Long,
    val amount: Double,
    val isIn: Boolean,
    val dateMillis: Long,
    val remark: String = "",
    val category: String = "",
    val mode: String = "Cash",
    val contact: String = "",
    val entryBy: String = "Sojib Khan",
    val uuid: String = java.util.UUID.randomUUID().toString(),
    val bookUuid: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    val deleted: Boolean = false
)

@Dao
interface CashDao {
    @Query("SELECT * FROM books WHERE deleted=0 ORDER BY createdAt ASC") fun books(): Flow<List<Book>>
    @Query("SELECT * FROM books") suspend fun allBooks(): List<Book>
    @Query("SELECT * FROM entries") suspend fun allEntries(): List<Entry>
    @Query("SELECT * FROM books WHERE uuid=:uuid LIMIT 1") suspend fun bookByUuid(uuid: String): Book?
    @Query("SELECT * FROM entries WHERE uuid=:uuid LIMIT 1") suspend fun entryByUuid(uuid: String): Entry?
    @Query("SELECT * FROM entries WHERE bookId=:bookId AND deleted=0 ORDER BY dateMillis DESC, id DESC") fun entries(bookId: Long): Flow<List<Entry>>
    @Insert suspend fun insertBook(b: Book): Long
    @Update suspend fun updateBook(b: Book)
    @Query("DELETE FROM books WHERE id=:id") suspend fun deleteBook(id: Long)
    @Query("DELETE FROM entries WHERE bookId=:bookId") suspend fun deleteEntriesOfBook(bookId: Long)
    @Insert suspend fun insertEntry(e: Entry): Long
    @Insert suspend fun insertEntries(list: List<Entry>)
    @Update suspend fun updateEntry(e: Entry)
    @Delete suspend fun deleteEntry(e: Entry)
}

@Database(entities = [Book::class, Entry::class], version = 1, exportSchema = false)
abstract class CashDb : RoomDatabase() {
    abstract fun dao(): CashDao
    companion object {
        @Volatile private var inst: CashDb? = null
        fun get(ctx: Context): CashDb = inst ?: synchronized(this) {
            inst ?: Room.databaseBuilder(ctx.applicationContext, CashDb::class.java, "cashbook.db").build().also { inst = it }
        }
    }
}

/** CSV import/export matching the old app's backup format:
 *  "Date","Time","Remark","Entry by","Mode","Cash In","Cash Out","Balance"
 *  e.g. "04 July 2026","3:26 am","","Sojib Khan","Cash",305,,305 */
object CsvIO {
    data class Parsed(val dateMillis: Long, val remark: String, val entryBy: String, val mode: String, val amount: Double, val isIn: Boolean)

    fun parse(text: String): List<Parsed> {
        val rows = parseRows(text.removePrefix("\uFEFF"))
        if (rows.isEmpty()) return emptyList()
        val header = rows.first().map { it.trim().lowercase() }
        val hasHeader = header.any { it.contains("date") } && header.any { it.contains("cash") }
        val body = if (hasHeader) rows.drop(1) else rows
        val out = mutableListOf<Parsed>()
        for (r in body) {
            if (r.size < 7) continue
            val cashIn = r[5].replace(",", "").trim().toDoubleOrNull()
            val cashOut = r[6].replace(",", "").trim().toDoubleOrNull()
            val isIn = cashIn != null && cashIn != 0.0
            val amount = if (isIn) cashIn!! else (cashOut ?: continue)
            if (amount == 0.0) continue
            out += Parsed(parseDateTime(r[0].trim(), r[1].trim()), r[2].trim(), r[3].trim().ifEmpty { "Sojib Khan" }, r[4].trim().ifEmpty { "Cash" }, kotlin.math.abs(amount), isIn)
        }
        return out
    }

    fun parseDateTime(date: String, time: String): Long {
        val patterns = listOf("dd MMMM yyyy h:mm a", "d MMMM yyyy h:mm a", "dd/MM/yyyy h:mm a", "yyyy-MM-dd h:mm a", "dd MMMM yyyy", "d MMMM yyyy")
        val combined = "$date $time".trim()
        for (p in patterns) {
            try { return SimpleDateFormat(p, Locale.ENGLISH).parse(combined)?.time ?: continue } catch (_: Exception) {}
            try { return SimpleDateFormat(p, Locale.ENGLISH).parse(date)?.time ?: continue } catch (_: Exception) {}
        }
        return System.currentTimeMillis()
    }

    fun export(entries: List<Entry>): String {
        val df = SimpleDateFormat("dd MMMM yyyy", Locale.ENGLISH)
        val tf = SimpleDateFormat("h:mm a", Locale.ENGLISH)
        val sb = StringBuilder("\"Date\",\"Time\",\"Remark\",\"Entry by\",\"Mode\",\"Cash In\",\"Cash Out\",\"Balance\"\n")
        var bal = 0.0
        for (e in entries.sortedWith(compareBy({ it.dateMillis }, { it.id }))) {
            bal += if (e.isIn) e.amount else -e.amount
            fun q(s: String) = "\"" + s.replace("\"", "\"\"") + "\""
            fun n(v: Double) = if (v % 1.0 == 0.0) v.toLong().toString() else v.toString()
            sb.append(q(df.format(e.dateMillis))).append(',').append(q(tf.format(e.dateMillis).lowercase())).append(',')
                .append(q(e.remark)).append(',').append(q(e.entryBy)).append(',').append(q(e.mode)).append(',')
                .append(if (e.isIn) n(e.amount) else "").append(',').append(if (e.isIn) "" else n(e.amount)).append(',')
                .append(n(bal)).append('\n')
        }
        return sb.toString()
    }

    private fun parseRows(text: String): List<List<String>> {
        val rows = mutableListOf<List<String>>(); var row = mutableListOf<String>(); var cur = StringBuilder(); var inQ = false; var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                inQ && c == '"' && i + 1 < text.length && text[i + 1] == '"' -> { cur.append('"'); i++ }
                c == '"' -> inQ = !inQ
                !inQ && c == ',' -> { row.add(cur.toString()); cur = StringBuilder() }
                !inQ && (c == '\n' || c == '\r') -> {
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    row.add(cur.toString()); cur = StringBuilder()
                    if (row.any { it.isNotBlank() }) rows.add(row); row = mutableListOf()
                }
                else -> cur.append(c)
            }
            i++
        }
        if (cur.isNotEmpty() || row.isNotEmpty()) { row.add(cur.toString()); if (row.any { it.isNotBlank() }) rows.add(row) }
        return rows
    }
}
