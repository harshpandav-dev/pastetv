package app.pastetv

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.Socket

/** Talks to the real server over a socket. */
class ServerTest {
    private val tv = object : Tv {
        override val name = "Test TV"
        override var field: Long? = 7
        override val keyboardChosen = true
        override val keysOnly = false
        override val app = "test"
        override val text = "in the box"
        override val site = "https://site.example"
        var launched = ""
        override fun replace(field: Long, text: String) = type(field, "all:$text")
        override fun apps() = listOf(TvApp("com.video", "Video"))
        override fun picture(app: String) = if (app == "com.video") byteArrayOf(-1, 0, 7) else null
        override fun openApp(app: String): String? = if (app == "com.video") null.also { launched = app } else "no_app"
        var pressed = ""
        override fun press(key: String): Boolean { pressed = key; return key != "back" }
        var typed = ""
        var opened = ""
        override fun changed() {}
        override fun type(field: Long, text: String) = (field == this.field).also { if (it) typed = text }
        override fun action(action: String): Boolean = if (action == "enter") true else error("boom")
        override fun openLink(url: String): String? { opened = url; return null }
    }
    private val fromTv = Clips(MemoryStore())
    private val pairing = Pairing(MemoryStore())
    private val server = HttpServer(Api(tv, Clips(MemoryStore()), fromTv, pairing) { it.toByteArray() }::handle)
    private val port = server.start(listOf(0))
    private val token = pairing.pair(pairing.code, "Phone")!!

    @After fun stop() = server.stop()

    private fun raw(text: String): String = Socket(InetAddress.getLoopbackAddress(), port).use {
        it.soTimeout = 5000
        it.getOutputStream().write(text.toByteArray())
        it.getInputStream().readBytes().decodeToString()
    }

    private fun call(
        method: String, path: String, body: String = "", auth: String? = token, host: String = "127.0.0.1:$port", marker: Boolean = true,
    ): Pair<Int, String> {
        val r = raw(
            "$method $path HTTP/1.1\r\nHost: $host\r\nContent-Length: ${body.toByteArray().size}\r\n" +
                (if (marker) "X-PasteTV: 1\r\n" else "") + (auth?.let { "Authorization: Bearer $it\r\n" } ?: "") + "\r\n" + body,
        )
        return r.split(' ')[1].toInt() to r.substringAfter("\r\n\r\n")
    }

    @Test fun `page is served, unknown files are not`() {
        assertEquals(200 to "index.html", call("GET", "/", auth = null, marker = false))
        assertEquals(404, call("GET", "/../secret", auth = null).first)
    }

    @Test fun `every private route needs a token`() {
        for (route in listOf("GET /api/state", "POST /api/clips", "POST /api/clips/top", "POST /api/clips/delete", "POST /api/type", "POST /api/action", "POST /api/open", "POST /api/key", "POST /api/from-tv/delete", "GET /api/apps", "GET /api/apps/picture/com.video", "POST /api/apps/open")) {
            val (method, path) = route.split(' ')
            assertEquals(route, 401, call(method, path, "{}", auth = null).first)
            assertEquals(route, 401, call(method, path, "{}", auth = "bad").first)
        }
    }

    @Test fun `other websites are refused`() {
        assertEquals(403, call("GET", "/api/state", host = "evil.example").first)
        assertEquals(403, call("GET", "/api/state", marker = false).first)
    }

    @Test fun `unicode text arrives unchanged and private text is hidden`() {
        assertEquals(200, call("POST", "/api/clips", """{"text":"नमस्ते 😀"}""").first)
        val state = JSONObject(call("POST", "/api/clips", """{"text":"secret","private":true}""").second)
        assertFalse(state.toString().contains("secret"))
        assertEquals("नमस्ते 😀", state.getJSONArray("clips").getJSONObject(1).getString("text"))
        assertEquals("Phone", state.getJSONArray("clips").getJSONObject(1).getString("from"))
    }

    @Test fun `typing goes only to the open text box`() {
        assertEquals(200, call("POST", "/api/type", """{"field":7,"text":"hi"}""").first)
        assertEquals("hi", tv.typed)
        assertEquals(409, call("POST", "/api/type", """{"field":6,"text":"no"}""").first)
        assertEquals("hi", tv.typed)
    }

    @Test fun `the phone sees the text in the box and can replace all of it`() {
        assertEquals("in the box", JSONObject(call("GET", "/api/state").second).getString("text"))
        assertEquals(200, call("POST", "/api/type", """{"field":7,"text":"new","replace":true}""").first)
        assertEquals("all:new", tv.typed)
    }

    @Test fun `apps are listed with a picture and only those can be opened`() {
        val apps = JSONObject(call("GET", "/api/apps").second).getJSONArray("apps")
        assertEquals("Video", apps.getJSONObject(0).getString("name"))
        assertTrue(raw("GET /api/apps/picture/com.video HTTP/1.1\r\nHost: 127.0.0.1\r\nX-PasteTV: 1\r\nAuthorization: Bearer $token\r\n\r\n").contains("Content-Type: image/webp\r\nContent-Length: 3"))
        assertEquals(404, call("GET", "/api/apps/picture/com.other").first)
        assertEquals(200, call("POST", "/api/apps/open", """{"id":"com.video"}""").first)
        assertEquals("com.video", tv.launched)
        assertEquals(409, call("POST", "/api/apps/open", """{"id":"com.other"}""").first)
    }

    @Test fun `text from the TV reaches the phone and can be deleted`() {
        val id = fromTv.add("from the couch", false, "TV").id
        assertTrue(call("GET", "/api/state").second.contains("from the couch"))
        assertEquals(200, call("POST", "/api/from-tv/delete", """{"id":$id}""").first)
        assertFalse(call("GET", "/api/state").second.contains("from the couch"))
    }

    @Test fun `only known remote keys are pressed`() {
        assertEquals(200, call("POST", "/api/key", """{"key":"up"}""").first)
        assertEquals("up", tv.pressed)
        assertEquals(400, call("POST", "/api/key", """{"key":"power"}""").first)
        assertEquals("up", tv.pressed)
        assertEquals(409, call("POST", "/api/key", """{"key":"back"}""").first)
    }

    @Test fun `only web links are opened`() {
        assertEquals(400, call("POST", "/api/open", """{"url":"intent://x"}""").first)
        assertEquals("", tv.opened)
        assertEquals(200, call("POST", "/api/open", """{"url":"https://a.com"}""").first)
        assertEquals("https://a.com", tv.opened)
    }

    @Test fun `bad requests get an answer and the server survives`() {
        assertEquals(400, call("POST", "/api/clips", "{oops").first)
        assertEquals(400, call("POST", "/api/clips", """{"text":" "}""").first)
        assertEquals(500, call("POST", "/api/action", """{"action":"clear"}""").first)
        assertTrue(raw("hello\r\n\r\n").startsWith("HTTP/1.1 400"))
        assertTrue(raw("POST /api/clips HTTP/1.1\r\nHost: 127.0.0.1\r\nContent-Length: 99999999\r\n\r\n").startsWith("HTTP/1.1 413"))
        assertEquals(200, call("GET", "/api/state").first)
    }

    @Test fun `only home network addresses may connect`() {
        fun local(ip: String) = HttpServer.isLocal(InetAddress.getByName(ip))
        for (ip in listOf("192.168.1.5", "10.0.0.2", "172.16.3.4", "127.0.0.1", "fe80::1", "fd00::1")) assertTrue(ip, local(ip))
        for (ip in listOf("8.8.8.8", "172.32.0.1", "2001:db8::1")) assertFalse(ip, local(ip))
    }
}
