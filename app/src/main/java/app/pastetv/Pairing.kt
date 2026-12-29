package app.pastetv

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom

/** The TV's code and the devices that used it. The code stays the same until it is changed on the TV. */
class Pairing(
    private val store: Store,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val random = SecureRandom()
    private class Device(val hash: String, val name: String)

    private val devices = ArrayList<Device>()
    private var failures = 0
    private var lockedUntil = 0L

    @get:Synchronized
    var code: String = store.get(CODE)?.takeIf { it.length == LENGTH } ?: newCode()
        private set

    init {
        runCatching {
            val saved = JSONArray(store.get(DEVICES) ?: "[]")
            for (i in 0 until saved.length()) {
                val o = saved.getJSONObject(i)
                devices += Device(o.getString("hash"), o.getString("name"))
            }
        }
    }

    @get:Synchronized
    val locked: Boolean get() = now() < lockedUntil

    /** Returns a token for the device, or null when the code is wrong or pairing is locked. */
    @Synchronized
    fun pair(tried: String, name: String): String? {
        if (locked) return null
        if (!same(clean(tried), code)) {
            if (++failures >= MAX_FAILURES) {
                failures = 0
                lockedUntil = now() + LOCK_MS
            }
            return null
        }
        failures = 0
        val token = ByteArray(32).also(random::nextBytes).hex()
        devices += Device(hash(token), name.trim().take(40).ifEmpty { "Device" })
        while (devices.size > MAX_DEVICES) devices.removeAt(0)
        save()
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

    /** Makes a new code and disconnects every device that used the old one. */
    @Synchronized
    fun changeCode() {
        code = newCode()
        failures = 0
        lockedUntil = 0
        devices.clear()
        save()
    }

    private fun newCode() = String(CharArray(LENGTH) { ALPHABET[random.nextInt(ALPHABET.length)] }).also { store.put(CODE, it) }

    private fun save() {
        val out = JSONArray()
        devices.forEach { out.put(JSONObject().put("hash", it.hash).put("name", it.name)) }
        store.put(DEVICES, out.toString())
    }

    private fun hash(s: String) = MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).hex()
    private fun same(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

    companion object {
        private const val CODE = "code"
        private const val DEVICES = "devices"

        /** No 0, O, 1, I or L, which look alike on a TV. */
        const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
        const val LENGTH = 8
        const val MAX_DEVICES = 20
        const val MAX_FAILURES = 10
        const val LOCK_MS = 10 * 60 * 1000L

        fun clean(code: String) = code.uppercase(java.util.Locale.ROOT).filter { it in 'A'..'Z' || it in '0'..'9' }
    }
}

fun ByteArray.hex() = joinToString("") { "%02x".format(it) }
