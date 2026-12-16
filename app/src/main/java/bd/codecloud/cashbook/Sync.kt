package bd.codecloud.cashbook

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** Online sync with your own Cashbook server — token auth, last-write-wins by updatedAt,
 *  tombstones (deleted=1) propagate. Offline-first: Room is source of truth on device. */
object Sync {
    const val DEFAULT_BASE = "https://your-server.example/cashbook"
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS).build()

    fun prefs(ctx: Context) = ctx.getSharedPreferences("cashbook_sync", Context.MODE_PRIVATE)
    fun base(ctx: Context) = prefs(ctx).getString("base", DEFAULT_BASE)!!.trimEnd('/')
    fun token(ctx: Context) = prefs(ctx).getString("token", "") ?: ""
    fun save(ctx: Context, base: String, token: String) { prefs(ctx).edit().putString("base", base.trimEnd('/')).putString("token", token.trim()).apply() }
    fun saveBase(ctx: Context, base: String) { prefs(ctx).edit().putString("base", base.trim().trimEnd('/')).apply() }
    fun email(ctx: Context) = prefs(ctx).getString("email", "") ?: ""
    fun name(ctx: Context) = prefs(ctx).getString("name", "") ?: ""
    fun isLoggedIn(ctx: Context) = token(ctx).isNotEmpty()
    fun logoutLocal(ctx: Context) { prefs(ctx).edit().remove("token").remove("email").remove("name").apply() }

    private suspend fun authCall(ctx: Context, action: String, payload: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(base(ctx) + "/api.php?action=" + action)
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        client.newCall(req).execute().use { r ->
            val body = r.body?.string() ?: ""
            val json = try { JSONObject(body) } catch (e: Exception) { throw Exception("সার্ভার উত্তর দেয়নি (HTTP ${r.code})") }
            if (!r.isSuccessful || !json.optBoolean("ok")) throw Exception(json.optString("error", "HTTP ${r.code}"))
            json
        }
    }
    suspend fun register(ctx: Context, name: String, email: String, password: String): String =
        authCall(ctx, "register", JSONObject().put("name", name).put("email", email.trim()).put("password", password)).optString("message", "কোড পাঠানো হয়েছে")
    suspend fun verify(ctx: Context, email: String, code: String): String =
        authCall(ctx, "verify", JSONObject().put("email", email.trim()).put("code", code.trim())).optString("message", "ভেরিফাই হয়েছে")
    suspend fun resend(ctx: Context, email: String): String =
        authCall(ctx, "resend", JSONObject().put("email", email.trim())).optString("message", "কোড পাঠানো হয়েছে")
    suspend fun login(ctx: Context, email: String, password: String): String {
        val j = authCall(ctx, "login", JSONObject().put("email", email.trim()).put("password", password))
        prefs(ctx).edit().putString("token", j.getString("token")).putString("email", j.optString("email", email.trim()))
            .putString("name", j.optString("name")).apply()
        return j.optString("message", "লগিন হয়েছে ✓")
    }
    suspend fun logout(ctx: Context) {
        try { withContext(Dispatchers.IO) {
            val req = Request.Builder().url(base(ctx) + "/api.php?action=logout")
                .header("Authorization", "Bearer " + token(ctx)).post("{}".toRequestBody("application/json".toMediaType())).build()
            client.newCall(req).execute().close()
        } } catch (e: Exception) { /* offline logout still clears locally */ }
        logoutLocal(ctx)
    }

    private fun bookJson(b: Book) = JSONObject().apply {
        put("uuid", b.uuid); put("name", b.name); put("created_at", b.createdAt); put("updated_at", b.updatedAt); put("deleted", if (b.deleted) 1 else 0)
    }
    private fun entryJson(e: Entry) = JSONObject().apply {
        put("uuid", e.uuid); put("book_uuid", e.bookUuid); put("amount", e.amount); put("is_in", if (e.isIn) 1 else 0)
        put("date_millis", e.dateMillis); put("remark", e.remark); put("category", e.category); put("mode", e.mode)
        put("contact", e.contact); put("entry_by", e.entryBy); put("updated_at", e.updatedAt); put("deleted", if (e.deleted) 1 else 0)
    }

    suspend fun ping(ctx: Context): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(base(ctx) + "/api.php?action=ping")
            .header("Authorization", "Bearer " + token(ctx)).build()
        client.newCall(req).execute().use { r ->
            val body = r.body?.string() ?: ""
            if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
            JSONObject(body).optString("message", "OK")
        }
    }

    /** Push all local + pull merged server state. Returns summary. */
    suspend fun sync(ctx: Context, dao: CashDao): String = withContext(Dispatchers.IO) {
        if (token(ctx).isEmpty()) throw Exception("আগে লগিন করুন")
        val payload = JSONObject().apply {
            put("books", JSONArray().apply { dao.allBooks().forEach { put(bookJson(it)) } })
            put("entries", JSONArray().apply { dao.allEntries().forEach { put(entryJson(it)) } })
        }
        val req = Request.Builder().url(base(ctx) + "/api.php?action=sync")
            .header("Authorization", "Bearer " + token(ctx))
            .post(payload.toString().toRequestBody("application/json".toMediaType())).build()
        val resp = client.newCall(req).execute().use { r ->
            val body = r.body?.string() ?: ""
            if (!r.isSuccessful) throw Exception("HTTP ${r.code}: " + body.take(120))
            JSONObject(body)
        }
        if (!resp.optBoolean("ok")) throw Exception(resp.optString("error", "Sync failed"))
        // Merge server books
        val sBooks = resp.optJSONArray("books") ?: JSONArray()
        for (i in 0 until sBooks.length()) {
            val o = sBooks.getJSONObject(i); val uuid = o.getString("uuid")
            val local = dao.bookByUuid(uuid)
            val remote = Book(id = local?.id ?: 0, uuid = uuid, name = o.optString("name"),
                createdAt = o.optLong("created_at"), updatedAt = o.optLong("updated_at"), deleted = o.optInt("deleted") == 1)
            if (local == null) dao.insertBook(remote)
            else if (remote.updatedAt > local.updatedAt) dao.updateBook(remote)
        }
        val bookIdByUuid = dao.allBooks().associate { it.uuid to it.id }
        val sEntries = resp.optJSONArray("entries") ?: JSONArray()
        var pulled = 0
        for (i in 0 until sEntries.length()) {
            val o = sEntries.getJSONObject(i); val uuid = o.getString("uuid")
            val local = dao.entryByUuid(uuid)
            val bookUuid = o.optString("book_uuid")
            val remote = Entry(id = local?.id ?: 0, bookId = bookIdByUuid[bookUuid] ?: continue, bookUuid = bookUuid,
                uuid = uuid, amount = o.optDouble("amount"), isIn = o.optInt("is_in") == 1, dateMillis = o.optLong("date_millis"),
                remark = o.optString("remark"), category = o.optString("category"), mode = o.optString("mode", "Cash"),
                contact = o.optString("contact"), entryBy = o.optString("entry_by", "Sojib Khan"),
                updatedAt = o.optLong("updated_at"), deleted = o.optInt("deleted") == 1)
            if (local == null) { dao.insertEntry(remote); pulled++ }
            else if (remote.updatedAt > local.updatedAt) { dao.updateEntry(remote); pulled++ }
        }
        "সিঙ্ক হয়েছে ✓ (সার্ভার থেকে $pulled টা আপডেট)"
    }
}
