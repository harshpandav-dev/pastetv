package app.pastetv

import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** What the web page can do on the TV. Implemented by [Hub]. */
interface Tv {
    val name: String

    /** Id of the open text box or app that can take text, or null when there is none. */
    val field: Long?

    /** True when the app on screen has no text box, so it gets text as single key presses. */
    val keysOnly: Boolean

    /** Package name of the app on screen. */
    val app: String

    /** What the open text box holds, or null when there is none or it is secret. */
    val text: String?

    /** Address of the PasteTV website, or empty. */
    val site: String
    val keyboardChosen: Boolean

    fun changed()

    /** Returns false when [field] is no longer the open text box. */
    fun type(field: Long, text: String): Boolean

    /** Like [type], but [text] replaces everything in the box. */
    fun replace(field: Long, text: String): Boolean
    fun action(action: String): Boolean

    /** Presses a remote control key. Returns false when the TV cannot take it. */
    fun press(key: String): Boolean

    /** Returns null on success, or an error code for the page. */
    fun openLink(url: String): String?

    fun apps(): List<TvApp>

    /** The app's picture for the phone, or null when there is no such app. */
    fun picture(app: String): ByteArray?

    /** Returns null on success, or an error code for the page. */
    fun openApp(app: String): String?
}

class TvApp(val id: String, val name: String)

/** The HTTP API used by the web page in assets/web. */
class Api(
    private val tv: Tv,
    private val clips: Clips,
    private val fromTv: Clips,
    private val pairing: Pairing,
    private val asset: (String) -> ByteArray?,
) {
    fun handle(r: Request): Response {
        if (!r.path.startsWith("/api/")) return page(r)
        // Browsers cannot send this header to another site without permission, which stops cross-site requests.
        if (r.headers["x-pastetv"] != "1") return error(403, "forbidden")
        return try {
            api(r)
        } catch (e: JSONException) {
            error(400, "bad_request")
        }
    }

    private fun api(r: Request): Response {
        val route = "${r.method} ${r.path}"
        if (route == "GET /api/info") {
            return ok(JSONObject().put("name", tv.name))
        }
        if (route == "POST /api/pair") {
            val body = JSONObject(r.body)
            if (pairing.locked) return error(403, "locked")
            val token = pairing.pair(body.getString("code"), body.optString("name"))
            tv.changed()
            return if (token == null) error(403, "wrong_code") else ok(JSONObject().put("token", token))
        }

        val device = pairing.deviceFor(r.headers["authorization"]?.removePrefix("Bearer "))
            ?: return error(401, "not_paired")
        if (r.method == "GET" && r.path.startsWith(PICTURE)) {
            return Response(200, "image/webp", tv.picture(r.path.removePrefix(PICTURE)) ?: return error(404, "not_found"))
        }
        when (route) {
            "GET /api/state" -> return ok(state())
            "GET /api/apps" -> {
                val list = JSONArray()
                tv.apps().forEach { list.put(JSONObject().put("id", it.id).put("name", it.name)) }
                return ok(JSONObject().put("apps", list))
            }
            "POST /api/apps/open" -> {
                tv.openApp(JSONObject(r.body).getString("id"))?.let { return error(409, it) }
                return ok(JSONObject())
            }
            "POST /api/clips" -> {
                val body = JSONObject(r.body)
                val text = body.getString("text")
                if (text.isBlank()) return error(400, "empty")
                clips.add(text, body.optBoolean("private"), device)
            }
            "POST /api/clips/top" ->
                if (!clips.moveToTop(JSONObject(r.body).getLong("id"))) return error(404, "not_found")
            "POST /api/clips/delete" -> {
                val body = JSONObject(r.body)
                if (body.optBoolean("all")) clips.clear() else clips.remove(body.getLong("id"))
            }
            "POST /api/from-tv/delete" -> {
                val body = JSONObject(r.body)
                if (body.optBoolean("all")) fromTv.clear() else fromTv.remove(body.getLong("id"))
            }
            "POST /api/type" -> {
                val body = JSONObject(r.body)
                val field = body.getLong("field")
                val text = body.getString("text")
                val done = if (body.optBoolean("replace")) tv.replace(field, text) else tv.type(field, text)
                if (!done) return error(409, "field_closed")
                return ok(JSONObject())
            }
            "POST /api/action" -> {
                val action = JSONObject(r.body).getString("action")
                if (action !in ACTIONS) return error(400, "bad_request")
                if (!tv.action(action)) return error(409, "field_closed")
                return ok(JSONObject())
            }
            "POST /api/key" -> {
                val key = JSONObject(r.body).getString("key")
                if (key !in KEYS) return error(400, "bad_request")
                if (!tv.press(key)) return error(409, "no_remote")
                return ok(JSONObject())
            }
            "POST /api/open" -> {
                val url = JSONObject(r.body).getString("url").trim()
                if (!TextLogic.isWebLink(url)) return error(400, "not_a_link")
                tv.openLink(url)?.let { return error(409, it) }
                return ok(JSONObject())
            }
            else -> return error(404, "not_found")
        }
        tv.changed()
        return ok(state())
    }

    private fun state(): JSONObject {
        val list = JSONArray()
        clips.all().forEach {
            list.put(
                JSONObject().put("id", it.id).put("text", if (it.private) "" else it.text)
                    .put("private", it.private).put("from", it.from).put("at", it.at),
            )
        }
        val received = JSONArray()
        fromTv.all().forEach { received.put(JSONObject().put("id", it.id).put("text", it.text)) }
        return JSONObject().put("fromTv", received).put("name", tv.name).put("field", tv.field ?: JSONObject.NULL)
            .put("keysOnly", tv.keysOnly).put("app", tv.app).put("keyboard", tv.keyboardChosen).put("clips", list)
            .put("text", tv.text ?: JSONObject.NULL).put("site", tv.site)
    }

    private fun page(r: Request): Response {
        val (file, type) = PAGES[r.path] ?: return Response(404, "text/plain", "Not found".toByteArray())
        if (r.method != "GET") return Response(404, "text/plain", "Not found".toByteArray())
        val bytes = asset(file) ?: return Response(404, "text/plain", "Not found".toByteArray())
        return Response(200, type, bytes)
    }

    private fun ok(o: JSONObject) = Response(200, "application/json", o.toString().toByteArray())
    private fun error(status: Int, code: String) =
        Response(status, "application/json", JSONObject().put("error", code).toString().toByteArray())

    companion object {
        val ACTIONS = setOf("enter", "clear")
        val KEYS = setOf("up", "down", "left", "right", "ok", "back", "home", "volume_up", "volume_down", "mute", "play", "delete")
        private const val PICTURE = "/api/apps/picture/"
        private val PAGES = mapOf(
            "/" to ("index.html" to "text/html"),
            "/app.css" to ("app.css" to "text/css"),
            "/app.js" to ("app.js" to "text/javascript"),
            "/icon.png" to ("icon.png" to "image/png"),
        )
    }
}
