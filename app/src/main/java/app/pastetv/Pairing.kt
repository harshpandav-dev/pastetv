package app.pastetv

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/** Pairing codes and device tokens. A code only works while the setup screen is open on the TV. */
class Pairing(private val store: Store, private val random: SecureRandom = SecureRandom()) {
    private class Device(val hash: String, val name: String)

    private val devices = ArrayList<Device>()
    private var failures = 0

    @get:Synchronized
    var code: String? = null
        private set

    init {
        runCatching {
            val saved = JSONArray(store.get(KEY) ?: "[]")
            for (i in 0 until saved.length()) {
                val o = saved.getJSONObject(i)
                devices += Device(o.getString("hash"), o.getString("name"))
            }
        }
    }

    @Synchronized
    fun open(): String {
        failures = 0
        return newCode()
    }

    @Synchronized
    fun close() {
        code = null
    }

    /** Returns a token for the device, or null when the code is wrong or pairing is closed. */
    @Synchronized
    fun pair(tried: String, name: String): String? {
        val current = code ?: return null
        if (!same(tried.filter(Char::isDigit), current)) {
            failures++
            // Change the code often, and stop completely when someone keeps guessing.
            if (failures >= MAX_FAILURES) code = null
            else if (failures % 5 == 0) newCode()
            return null
        }
        val token = ByteArray(32).also(random::nextBytes).hex()
        devices += Device(hash(token), name.trim().take(40).ifEmpty { "Device" })
        while (devices.size > MAX_DEVICES) devices.removeAt(0)
        save()
        newCode()
        return token
    }

    /** The name of the paired device that owns [token], or null. */
    @Synchronized
    fun deviceFor(token: String?): String? {
        if (token.isNullOrEmpty()) return null
        val h = hash(token)
        return devices.firstOrNull { same(it.hash, h) }?.name
    }

    @Synchronized
    fun deviceCount() = devices.size

    @Synchronized
    fun forgetAll() {
        devices.clear()
        save()
    }

    private fun newCode(): String = "%06d".format(java.util.Locale.ROOT, random.nextInt(1_000_000)).also { code = it }

    private fun save() {
        val out = JSONArray()
        devices.forEach { out.put(JSONObject().put("hash", it.hash).put("name", it.name)) }
        store.put(KEY, out.toString())
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).hex()
    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())
    private fun ByteArray.hex() = joinToString("") { "%02x".format(it) }

    companion object {
        private const val KEY = "devices"
        const val MAX_DEVICES = 20
        const val MAX_FAILURES = 20
    }
}
