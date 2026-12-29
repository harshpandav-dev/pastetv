package app.pastetv

import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager

/** The TV keyboard. Shows received texts next to the keys and is driven with the remote. */
class PasteKeyboard : InputMethodService(), KeyboardView.Actions {
    private var view: KeyboardView? = null
    private var lastField = 0L
    private var live = ""
    private var topClip = 0L
    private val held = HashSet<Int>()
    private val refresh: () -> Unit = { showClips() }

    override fun onCreate() {
        super.onCreate()
        hub.keyboard = this
        hub.listen(refresh)
    }

    override fun onDestroy() {
        hub.unlisten(refresh)
        if (hub.keyboard === this) {
            hub.keyboard = null
            hub.field = null
        }
        super.onDestroy()
    }

    override fun onCreateInputView(): View = KeyboardView(this, this).also { view = it }

    override fun onEvaluateFullscreenMode() = false

    // Remotes and TV boxes often count as a hardware keyboard. Show ours anyway.
    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean) = true

    override fun onStartInput(attribute: EditorInfo, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        if (!restarting || hub.field == null) {
            live = ""
            hub.field = ++lastField
        }
        // Apps such as YouTube draw their own keyboard and have no text box, but still take key presses.
        hub.keysOnly = attribute.inputType == InputType.TYPE_NULL
        hub.app = attribute.packageName.orEmpty()
    }

    override fun onFinishInput() {
        super.onFinishInput()
        hub.field = null
        live = ""
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        hub.publish()
        view?.setEnterLabel(enterLabel(info))
        if (!restarting) {
            topClip = 0
            view?.reset()
        }
        showClips()
    }

    private fun showClips() {
        val v = view ?: return
        val clips = hub.clips.all()
        v.setClips(clips.take(KeyboardView.CLIPS), hub.shownAddress())
        val top = clips.firstOrNull()?.id ?: 0
        // A text that has just arrived is selected, so one press of OK pastes it.
        if (top != topClip) v.selectFirst()
        topClip = top
    }

    // Remote control keys

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val v = view
        if (v == null || !isInputViewShown) return super.onKeyDown(keyCode, event)
        val used = when (keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> true.also { v.move(keyCode) }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_BUTTON_A ->
                true.also { if (event.repeatCount == 0 || v.selectedRepeats) v.press() }
            else -> false
        }
        if (used) held += keyCode
        return used || super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        held.remove(keyCode) || super.onKeyUp(keyCode, event)

    // Actions from the on-screen keys

    override fun insert(text: String) {
        currentInputConnection?.commitText(text, 1)
    }

    override fun paste(clip: Clip) {
        val ic = currentInputConnection ?: return
        ic.beginBatchEdit()
        if (TextLogic.shouldReplace(ic.getExtractedText(ExtractedTextRequest(), 0)?.text, clip.text)) empty(ic)
        ic.commitText(clip.text, 1)
        ic.endBatchEdit()
        if (clip.private) {
            hub.clips.remove(clip.id)
            hub.changed()
        }
    }

    override fun backspace() {
        val ic = currentInputConnection ?: return
        if (ic.getSelectedText(0).isNullOrEmpty()) ic.deleteSurroundingTextInCodePoints(1, 0) else ic.commitText("", 1)
    }

    override fun sendToPhone() {
        val ic = currentInputConnection ?: return
        val text = ic.getSelectedText(0)?.takeIf { it.isNotEmpty() }
            ?: ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = LONG }, 0)?.text
        val message = when {
            isPassword() -> R.string.kb_phone_password
            text.isNullOrBlank() -> R.string.kb_phone_empty
            else -> {
                hub.fromTv.add(text.toString(), false, "TV")
                R.string.kb_phone_sent
            }
        }
        view?.say(getString(message))
    }

    private fun isPassword(): Boolean {
        val type = currentInputEditorInfo?.inputType ?: 0
        return type and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION) in PASSWORDS
    }

    override fun moveCursor(keyCode: Int) = sendDownUpKeyEvents(keyCode)

    override fun clear() {
        // Without a text box, only what was typed from here can be deleted: more would act as Back in some apps.
        if (hub.keysOnly) typeKeys("") else currentInputConnection?.let(::empty)
        live = ""
    }

    override fun enter() {
        live = ""
        val ic = currentInputConnection ?: return
        val options = currentInputEditorInfo?.imeOptions ?: 0
        val action = options and EditorInfo.IME_MASK_ACTION
        val noAction = options and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        if (!noAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }

    override fun switchKeyboard() = getSystemService(InputMethodManager::class.java).showInputMethodPicker()

    // Calls from the web page

    fun liveType(field: Long, text: String): Boolean {
        val ic = currentInputConnection
        if (ic == null || field != hub.field) return false
        if (hub.keysOnly) {
            typeKeys(text)
            return true
        }
        val before = if (live.isEmpty()) "" else ic.getTextBeforeCursor(live.length, 0)
        val edit = TextLogic.liveEdit(live, text, before)
        ic.beginBatchEdit()
        if (edit.deleteBefore > 0) ic.deleteSurroundingText(edit.deleteBefore, 0)
        if (edit.insert.isNotEmpty()) ic.commitText(edit.insert, 1)
        ic.endBatchEdit()
        live = text
        return true
    }

    /** The text in the open box, or null when it is secret, very long or the app does not say. */
    fun boxText(): String? {
        if (isPassword()) return null
        val all = currentInputConnection?.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = LONG }, 0)
        return all?.takeIf { it.startOffset <= 0 }?.text?.toString()?.takeIf { it.length <= MAX_BOX }
    }

    /** Makes [text] the whole text of the open box, changing only the part that differs. */
    fun replaceAll(field: Long, text: String): Boolean {
        val ic = currentInputConnection
        if (ic == null || field != hub.field) return false
        val old = (if (hub.keysOnly) null else boxText()) ?: return liveType(field, text)
        live = text
        if (old == text) return true
        val same = TextLogic.liveEdit(old, text, null).let { old.length - it.deleteBefore }
        ic.beginBatchEdit()
        ic.finishComposingText()
        ic.setSelection(same, old.length)
        ic.commitText(text.substring(same), 1)
        ic.endBatchEdit()
        return true
    }

    fun remoteAction(action: String): Boolean {
        if (hub.field == null || currentInputConnection == null) return false
        if (action == "enter") enter() else clear()
        return true
    }

    /** Turns what was typed so far into [text] with key presses only. */
    private fun typeKeys(text: String) {
        val ic = currentInputConnection ?: return
        val map = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD)
        val next = TextLogic.typeable(text) { map.getEvents(charArrayOf(it)) != null }
        val edit = TextLogic.liveEdit(live, next, null)
        repeat(edit.deleteBefore) { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }
        for (event in map.getEvents(edit.insert.toCharArray()).orEmpty()) ic.sendKeyEvent(event)
        live = next
    }

    fun remoteKey(key: String): Boolean {
        if (key == "delete") {
            if (currentInputConnection == null) return false
            if (hub.keysOnly) sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) else backspace()
            live = live.dropLast(1)
            return true
        }
        val code = REMOTE[key] ?: return false
        val v = view
        if (v != null && isInputViewShown) {
            when (key) {
                "ok" -> v.press()
                "back" -> requestHideSelf(0)
                else -> v.move(code)
            }
            return true
        }
        if (currentInputConnection == null) return false
        sendDownUpKeyEvents(code)
        return true
    }

    private fun empty(ic: InputConnection) {
        ic.beginBatchEdit()
        ic.finishComposingText()
        if (!ic.getSelectedText(0).isNullOrEmpty()) ic.commitText("", 1)
        ic.deleteSurroundingText(LONG, LONG)
        ic.endBatchEdit()
    }

    private fun enterLabel(info: EditorInfo) = getString(
        when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_GO -> R.string.kb_go
            EditorInfo.IME_ACTION_SEARCH -> R.string.kb_search
            EditorInfo.IME_ACTION_SEND -> R.string.kb_send
            EditorInfo.IME_ACTION_NEXT -> R.string.kb_next
            EditorInfo.IME_ACTION_DONE -> R.string.kb_done
            else -> R.string.kb_enter
        },
    )

    private companion object {
        const val LONG = 100_000
        const val MAX_BOX = 5_000
        val REMOTE = mapOf(
            "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN,
            "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
            "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "back" to KeyEvent.KEYCODE_BACK,
        )
        val PASSWORDS = setOf(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD,
        )
    }
}
