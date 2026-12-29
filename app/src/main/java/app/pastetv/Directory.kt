package app.pastetv

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Tells the PasteTV website which home address this TV has now, so a saved TV still opens after the
 * router gives it a new one. Only the address and a one-way id made from the code are sent.
 */
class Directory(private val site: String, private val store: Store) {
    private val worker = Executors.newSingleThreadScheduledExecutor { Thread(it, "pastetv-directory").apply { isDaemon = true } }
    private val owner = store.get(OWNER) ?: ByteArray(32).also { SecureRandom().nextBytes(it) }.hex().also { store.put(OWNER, it) }

    // Used on the worker thread only.
    private var sent = ""
    private var sentAt = 0L
    private var waiting: ScheduledFuture<*>? = null
    private var idCode = ""
    private var id = ""

    /** Sends the address if it is new or was last sent a while ago, or always with [force]. Safe to call often. */
    fun update(code: String, address: String?, force: Boolean) {
        if (site.isEmpty() || address == null) return
        worker.execute {
            if (force) sent = ""
            send(code, address, 0)
        }
    }

    private fun send(code: String, address: String, attempt: Int) {
        waiting?.cancel(false)
        val key = "$code $address"
        if (key == sent && System.currentTimeMillis() - sentAt < REFRESH_MS) return
        try {
            if (code != idCode) {
                id = idFor(code)
                idCode = code
            }
            val c = URL("$site/api/tv").openConnection() as HttpURLConnection
            try {
                c.requestMethod = "POST"
                c.connectTimeout = 10_000
                c.readTimeout = 10_000
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use {
                    it.write(JSONObject().put("id", id).put("owner", owner).put("address", address).toString().toByteArray())
                }
                check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            } finally {
                c.disconnect()
            }
            sent = key
            sentAt = System.currentTimeMillis()
        } catch (e: Exception) {
            Log.w("PasteTV", "Address not sent: ${e.message}")
            if (attempt < 5) waiting = worker.schedule({ retry(code, address, attempt + 1) }, 30L shl attempt, TimeUnit.SECONDS)
        }
    }

    private fun retry(code: String, address: String, attempt: Int) {
        // A newer address or code may have been sent while this one was waiting.
        if (latest() == "$code $address") send(code, address, attempt)
    }

    /** The code and address that are right now; set by [Hub]. */
    var latest: () -> String = { "" }

    companion object {
        private const val OWNER = "owner"
        private const val REFRESH_MS = 24 * 60 * 60 * 1000L

        /** Must match idFor() in site/app.js. Slow on purpose, so the id cannot be turned back into the code. */
        fun idFor(code: String): String {
            val spec = PBEKeySpec(code.toCharArray(), "pastetv-directory-v1".toByteArray(), 100_000, 256)
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded.hex()
        }
    }
}
