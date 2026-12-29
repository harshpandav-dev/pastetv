package app.pastetv

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Keyboard windows never get focus, so the selected key is tracked here and moved with the remote.
 */
@SuppressLint("ViewConstructor")
class KeyboardView(context: Context, private val actions: Actions) : LinearLayout(context) {

    interface Actions {
        fun insert(text: String)
        fun paste(clip: Clip)
        fun backspace()
        fun moveCursor(keyCode: Int)
        fun clear()
        fun sendToPhone()
        fun enter()
        fun switchKeyboard()
    }

    private class Key(val view: TextView, val repeats: Boolean, val press: () -> Unit)

    private val clipKeys = ArrayList<Key>()
    private val keys = ArrayList<Key>()
    private val letters = ArrayList<TextView>()
    private var selected: Key? = null
    private var shift = false
    private var symbols = false

    private var usualHint = ""
    private val restoreHint = Runnable { hint.text = usualHint }
    private val hint = context.label("", 12f, R.color.muted)
    private val clipList = column()
    private val shiftKey: TextView
    private val symbolKey: TextView
    private val enterKey: TextView

    val selectedRepeats: Boolean get() = selected?.repeats == true

    init {
        orientation = HORIZONTAL
        // Some apps give this window focus after all, which would highlight a second key.
        descendantFocusability = FOCUS_BLOCK_DESCENDANTS
        setBackgroundColor(context.getColor(R.color.panel))
        setPadding(dp(40), dp(14), dp(40), dp(24))

        val left = column()
        left.addView(hint)
        left.addView(clipList, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        val phoneRow = row()
        addKey(phoneRow, context.getString(R.string.kb_phone), 1f) { actions.sendToPhone() }
        addKey(phoneRow, context.getString(R.string.kb_switch), 1f) { actions.switchKeyboard() }
        left.addView(phoneRow)
        val leftRow = row()
        addKey(leftRow, context.getString(R.string.kb_clear), 1f) { actions.clear() }
        enterKey = addKey(leftRow, context.getString(R.string.kb_enter), 1f, fill = R.color.accent) { actions.enter() }
        left.addView(leftRow)
        addView(left, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply { marginEnd = dp(24) })

        val right = column()
        for (r in 0 until 4) {
            val line = row()
            for (c in 0 until 10) {
                val i = r * 10 + c
                letters += addKey(line, "", 1f) { type(i) }
            }
            right.addView(line)
        }
        val tools = row()
        shiftKey = addKey(tools, context.getString(R.string.kb_shift), 1f) { shift = !shift; showLetters() }
        symbolKey = addKey(tools, "", 1f) { symbols = !symbols; showLetters() }
        addKey(tools, "◀", 1f, R.string.kb_left, repeats = true) { actions.moveCursor(KeyEvent.KEYCODE_DPAD_LEFT) }
        addKey(tools, "▶", 1f, R.string.kb_right, repeats = true) { actions.moveCursor(KeyEvent.KEYCODE_DPAD_RIGHT) }
        addKey(tools, "⌫", 1f, R.string.kb_backspace, repeats = true) { actions.backspace() }
        right.addView(tools)
        val words = row()
        for (w in listOf("https://", "www.", ".com")) addKey(words, w, 1f) { actions.insert(w) }
        addKey(words, context.getString(R.string.kb_space), 1f) { actions.insert(" ") }
        right.addView(words)
        addView(right, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.1f))
        showLetters()
    }

    fun reset() {
        shift = false
        symbols = false
        showLetters()
        selectFirst()
    }

    fun setEnterLabel(text: String) {
        enterKey.text = text
    }

    fun setClips(clips: List<Clip>, address: String?) {
        val old = clipKeys.indexOf(selected)
        clipKeys.clear()
        clipList.removeAllViews()
        usualHint = if (clips.isEmpty()) "" else context.getString(R.string.kb_paste_hint)
        hint.text = usualHint
        for (clip in clips) {
            val text = if (clip.private) context.getString(R.string.kb_private) else clip.text.trim().replace('\n', ' ')
            val view = context.button(text, 14f).apply {
                maxLines = 1
                // The end of a link is what tells two links apart, so cut the middle.
                ellipsize = TextUtils.TruncateAt.MIDDLE
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(12), 0, dp(12), 0)
            }
            val key = Key(view, false) { actions.paste(clip) }
            view.setOnClickListener { key.press() }
            clipKeys += key
            clipList.addView(view, LayoutParams(LayoutParams.MATCH_PARENT, dp(34)).apply { topMargin = dp(5) })
        }
        if (clips.isEmpty()) {
            val text = if (address == null) context.getString(R.string.kb_no_network) else context.getString(R.string.kb_empty, address)
            val notice = context.label(text, 15f).apply {
                setPadding(dp(16), dp(14), dp(16), dp(14))
                setLineSpacing(dp(3).toFloat(), 1f)
                background = GradientDrawable().apply {
                    cornerRadius = dp(10).toFloat()
                    setColor(context.getColor(R.color.notice))
                }
            }
            clipList.addView(notice, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(5) })
        }
        if (old >= 0) select(clipKeys.getOrNull(old) ?: first()) else if (selected == null) selectFirst()
    }

    /** Shows a short message above the received texts. */
    fun say(message: String) {
        hint.text = message
        hint.removeCallbacks(restoreHint)
        hint.postDelayed(restoreHint, 4_000)
    }

    fun selectFirst() = select(first())

    fun press() {
        selected?.press?.invoke()
    }

    /** Moves to the nearest key in the direction of [keyCode]. */
    fun move(keyCode: Int) {
        val from = selected ?: return selectFirst()
        val x = from.view.centerX()
        val y = from.view.centerY()
        val vertical = keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN
        val sign = if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -1 else 1
        val next = (clipKeys + keys).filter { it !== from }.mapNotNull { key ->
            val dx = key.view.centerX() - x
            val dy = key.view.centerY() - y
            val ahead = sign * if (vertical) dy else dx
            // Sideways keys must share the row; a clip row is taller, so allow half a key of slack.
            val aside = if (vertical) gap(from.view, key.view) else abs(dy)
            val reachable = if (vertical) ahead > 0 else ahead > 0 && aside <= (from.view.height + key.view.height) / 2
            if (reachable) key to (if (vertical) ahead + aside * 3 else ahead + aside * 2) else null
        }.minByOrNull { it.second }?.first
        if (next != null) select(next)
    }

    /** Horizontal distance between two keys; 0 when one is above the other. */
    private fun gap(a: View, b: View) = maxOf(0, abs(a.centerX() - b.centerX()) - (a.width + b.width) / 2) +
        abs(a.centerX() - b.centerX()) / 8

    private fun first() = clipKeys.firstOrNull() ?: keys.first { it.view === letters[10] }

    private fun select(key: Key) {
        selected?.view?.isSelected = false
        selected = key
        key.view.isSelected = true
    }

    private fun type(i: Int) {
        actions.insert(letters[i].text.toString())
        if (shift) {
            shift = false
            showLetters()
        }
    }

    private fun showLetters() {
        val set = if (symbols) SYMBOLS else LETTERS
        letters.forEachIndexed { i, v -> v.text = set[i].toString().let { if (shift) it.uppercase() else it } }
        symbolKey.text = if (symbols) "abc" else "#+="
        shiftKey.paint.isUnderlineText = shift
        shiftKey.invalidate()
    }

    private fun column() = LinearLayout(context).apply { orientation = VERTICAL }
    private fun row() = LinearLayout(context).apply { orientation = HORIZONTAL }

    private fun addKey(
        row: LinearLayout, text: String, weight: Float, description: Int = 0,
        repeats: Boolean = false, fill: Int = R.color.key, press: () -> Unit,
    ): TextView {
        val view = context.button(text, 14f, fill).apply {
            gravity = Gravity.CENTER
            maxLines = 1
            if (description != 0) contentDescription = context.getString(description)
        }
        val key = Key(view, repeats, press)
        view.setOnClickListener { key.press() }
        keys += key
        row.addView(view, LayoutParams(0, dp(31), weight).apply { setMargins(dp(2), dp(2), dp(2), dp(2)) })
        return view
    }

    private fun dp(v: Int) = context.dp(v)

    companion object {
        const val CLIPS = 3
        const val LETTERS = "1234567890qwertyuiopasdfghjkl/zxcvbnm.-_"
        const val SYMBOLS = "1234567890!@#$%^&*()+=[]{}<>\\|;:'\",?/`~€"
    }
}
