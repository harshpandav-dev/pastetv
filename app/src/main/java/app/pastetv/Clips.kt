package app.pastetv

import org.json.JSONArray
import org.json.JSONObject

data class Clip(val id: Long, val text: String, val private: Boolean, val from: String, val at: Long)

/** Small key-value store, so the logic below can be tested without Android. */
interface Store {
    fun get(key: String): String?
    fun put(key: String, value: String?)
}

/** Received texts, newest first. Private ones stay in memory only and expire. */
class Clips(private val store: Store, private val now: () -> Long = System::currentTimeMillis) {
    private val items = ArrayList<Clip>()
    private var nextId = 1L

    init {
        runCatching {
            val saved = JSONArray(store.get(KEY) ?: "[]")
            for (i in 0 until saved.length()) {
                val o = saved.getJSONObject(i)
                items += Clip(nextId++, o.getString("text"), false, o.optString("from"), o.getLong("at"))
            }
        }
    }

    @Synchronized
    fun all(): List<Clip> {
        items.removeAll { it.private && now() - it.at > PRIVATE_TTL_MS }
        return items.toList()
    }

    @Synchronized
    fun add(text: String, private: Boolean, from: String): Clip {
        items.removeAll { it.text == text }
        val clip = Clip(nextId++, text, private, from, now())
        items.add(0, clip)
        while (items.size > MAX) items.removeAt(items.lastIndex)
        save()
        return clip
    }

    @Synchronized
    fun moveToTop(id: Long): Boolean {
        val clip = items.find { it.id == id } ?: return false
        items.remove(clip)
        // A private text keeps its first time, so it still expires.
        items.add(0, if (clip.private) clip else clip.copy(at = now()))
        save()
        return true
    }

    @Synchronized
    fun remove(id: Long) {
        items.removeAll { it.id == id }
        save()
    }

    @Synchronized
    fun clear() {
        items.clear()
        save()
    }

    private fun save() {
        val out = JSONArray()
        items.filter { !it.private }.forEach {
            out.put(JSONObject().put("text", it.text).put("from", it.from).put("at", it.at))
        }
        store.put(KEY, out.toString())
    }

    companion object {
        private const val KEY = "clips"
        const val MAX = 20
        const val PRIVATE_TTL_MS = 10 * 60 * 1000L
    }
}
