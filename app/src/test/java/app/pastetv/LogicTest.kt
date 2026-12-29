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

    @Test fun `apps without a text box get only what keys can type`() {
        val ascii = { c: Char -> c.code < 128 }
        assertEquals("song 2", TextLogic.typeable("song नमस्ते😀2", ascii))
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
    private var time = 0L
    private val store = MemoryStore()
    private fun load() = Pairing(store) { time }
    private val pairing = load()

    @Test fun `code stays the same after a restart`() {
        assertEquals(Pairing.LENGTH, pairing.code.length)
        assertTrue(pairing.code.all { it in Pairing.ALPHABET })
        assertEquals(pairing.code, load().code)
    }

    @Test fun `code works again and again, however it is written`() {
        val c = pairing.code
        val written = " ${c.take(4).lowercase()}-${c.drop(4)} "
        assertNotNull(pairing.pair(written, "x"))
        assertNotNull(pairing.pair(c, "x"))
    }

    @Test fun `token works after a restart and is not stored in plain text`() {
        val token = pairing.pair(pairing.code, "Phone")!!
        assertFalse(store.map.values.any { it!!.contains(token) })
        assertEquals("Phone", load().deviceFor(token))
        assertNull(pairing.deviceFor("wrong"))
        assertNull(pairing.deviceFor(null))
    }

    @Test fun `changing the code disconnects everyone`() {
        val old = pairing.code
        val token = pairing.pair(old, "x")
        pairing.changeCode()
        assertNotEquals(old, pairing.code)
        assertNull(pairing.deviceFor(token))
        assertNull(pairing.pair(old, "x"))
        assertEquals(pairing.code, load().code)
    }

    @Test fun `guessing locks pairing for a while but not paired devices`() {
        val token = pairing.pair(pairing.code, "x")
        repeat(Pairing.MAX_FAILURES) { assertNull(pairing.pair("x", "x")) }
        assertTrue(pairing.locked)
        assertNull(pairing.pair(pairing.code, "x"))
        assertNotNull(pairing.deviceFor(token))
        time += Pairing.LOCK_MS
        assertNotNull(pairing.pair(pairing.code, "x"))
    }
}

class DirectoryTest {
    /** The same value is checked in site/test.mjs, so the TV and the website always agree. */
    @Test fun `id matches the website`() {
        assertEquals("b4b10c8ed060d242704e3ca609f4493a0f59634538701d1d5b6ef3ba19b8dd1b", Directory.idFor("K7MP4XQ9"))
    }
}
