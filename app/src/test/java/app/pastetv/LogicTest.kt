package app.pastetv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryStore : Store {
    val map = HashMap<String, String?>()
    override fun get(key: String) = map[key]
    override fun put(key: String, value: String?) { map[key] = value }
}

class TextLogicTest {
    private fun apply(box: String, old: String, new: String): String {
        val e = TextLogic.liveEdit(old, new, box.takeLast(old.length))
        return box.dropLast(e.deleteBefore) + e.insert
    }

    @Test fun `typing, deleting and correcting follow the phone`() {
        assertEquals("abc", apply("ab", "ab", "abc"))
        assertEquals("a", apply("abc", "abc", "a"))
        assertEquals("the cat", apply("teh cat", "teh cat", "the cat"))
        assertEquals("x: hello", apply("x: hell", "hell", "hello"))
        assertEquals("", apply("abc", "abc", ""))
    }

    @Test fun `text changed on the TV is never deleted`() {
        assertEquals("other!", apply("other", "hello", "hello!"))
    }

    @Test fun `emoji are not cut in half`() {
        val e = TextLogic.liveEdit("😀", "😁", "😀")
        assertEquals(2, e.deleteBefore)
        assertEquals("😁", e.insert)
    }

    @Test fun `a link replaces only a bare prefix`() {
        assertTrue(TextLogic.shouldReplace("http://", "https://a.com"))
        assertTrue(TextLogic.shouldReplace(" HTTPS://www. ", "https://a.com"))
        assertFalse(TextLogic.shouldReplace("http://b.com", "https://a.com"))
        assertFalse(TextLogic.shouldReplace("http://", "hello"))
        assertFalse(TextLogic.shouldReplace("", "https://a.com"))
        assertFalse(TextLogic.shouldReplace(null, "https://a.com"))
    }

    @Test fun `only web links can be opened`() {
        assertTrue(TextLogic.isWebLink("https://a.com/x?y=1#z"))
        for (bad in listOf("intent://x", "file:///etc", "javascript:1", "https://", "http:///x", "https://a b", "a.com")) {
            assertFalse(bad, TextLogic.isWebLink(bad))
        }
    }
}

class ClipsTest {
    private var time = 1000L
    private val store = MemoryStore()
    private val clips = Clips(store) { time }

    @Test fun `newest first, no doubles, limited`() {
        clips.add("a", false, "x"); clips.add("b", false, "x"); clips.add("a", false, "x")
        assertEquals(listOf("a", "b"), clips.all().map { it.text })
        repeat(50) { clips.add("n$it", false, "x") }
        assertEquals(Clips.MAX, clips.all().size)
    }

    @Test fun `history survives a restart but private text does not`() {
        clips.add("open", false, "x"); clips.add("secret", true, "x")
        assertFalse(store.map.values.any { it!!.contains("secret") })
        assertEquals(listOf("open"), Clips(store) { time }.all().map { it.text })
    }

    @Test fun `private text expires even when moved to the top`() {
        val id = clips.add("secret", true, "x").id
        time += Clips.PRIVATE_TTL_MS - 1
        assertTrue(clips.moveToTop(id))
        assertEquals(1, clips.all().size)
        time += 2
        assertEquals(0, clips.all().size)
    }

    @Test fun `damaged history does not crash`() {
        store.put("clips", "{oops")
        assertEquals(0, Clips(store).all().size)
    }
}

class PairingTest {
    private val store = MemoryStore()
    private val pairing = Pairing(store)

    @Test fun `closed until the setup screen opens`() {
        assertNull(pairing.pair("000000", "x"))
        val code = pairing.open()
        pairing.close()
        assertNull(pairing.pair(code, "x"))
    }

    @Test fun `token works after a restart and is not stored in plain text`() {
        val token = pairing.pair(pairing.open().chunked(3).joinToString(" "), "Phone")
        assertNotNull(token)
        assertFalse(store.map.values.any { it!!.contains(token!!) })
        assertEquals("Phone", Pairing(store).deviceFor(token))
        assertNull(pairing.deviceFor("wrong"))
        assertNull(pairing.deviceFor(null))
        pairing.forgetAll()
        assertNull(pairing.deviceFor(token))
    }

    @Test fun `guessing changes the code and then locks pairing`() {
        val first = pairing.open()
        repeat(5) { assertNull(pairing.pair("x", "x")) }
        assertNotEquals(first, pairing.code)
        repeat(Pairing.MAX_FAILURES) { pairing.pair("x", "x") }
        assertNull(pairing.code)
    }
}
