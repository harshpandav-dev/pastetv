package app.pastetv

/** Pure text rules, kept free of Android classes so they can be unit tested. */
object TextLogic {

    data class Edit(val deleteBefore: Int, val insert: String)

    /**
     * The smallest edit at the cursor that turns [old] (what we typed so far) into [new].
     * [beforeCursor] is what the text box really holds. If somebody changed it with the remote,
     * nothing is deleted, so their text is never lost.
     */
    fun liveEdit(old: String, new: String, beforeCursor: CharSequence?): Edit {
        var same = 0
        val max = minOf(old.length, new.length)
        while (same < max && old[same] == new[same]) same++
        // Never cut an emoji (surrogate pair) in half.
        if (same > 0 && old[same - 1].isHighSurrogate()) same--
        val untouched = beforeCursor == null || beforeCursor.endsWith(old)
        return Edit(if (untouched) old.length - same else 0, new.substring(same))
    }

    /** The part of [text] that an app without a text box can take, as far as [canType] knows. */
    fun typeable(text: String, canType: (Char) -> Boolean): String = text.filter { !it.isSurrogate() && canType(it) }

    /** Boxes often start with "http://". Pasting a full link there must replace it, not follow it. */
    fun shouldReplace(existing: CharSequence?, pasted: String): Boolean {
        val box = existing?.toString()?.trim()?.lowercase() ?: return false
        return isWebLink(pasted) && box in setOf("http://", "https://", "http://www.", "https://www.", "www.")
    }

    fun isWebLink(text: String): Boolean {
        val t = text.trim()
        if (t.any { it.isWhitespace() || it.isISOControl() }) return false
        val rest = when {
            t.startsWith("https://", ignoreCase = true) -> t.substring(8)
            t.startsWith("http://", ignoreCase = true) -> t.substring(7)
            else -> return false
        }
        return rest.isNotEmpty() && rest[0] !in "/?#"
    }
}
