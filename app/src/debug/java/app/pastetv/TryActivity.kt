package app.pastetv

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.webkit.WebView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView

/** Text boxes of different kinds, for trying the keyboard on a TV without a browser. */
class TryActivity : Activity() {
    private lateinit var status: TextView

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        status = label("Ready", 14f)
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(48), dp(20), dp(48), 0)
            addView(status)
        }
        fun box(name: String, type: Int, action: Int, text: String = "") = EditText(this).apply {
            hint = name
            inputType = type
            imeOptions = action
            setText(text)
            setSelection(text.length)
            setOnEditorActionListener { v, id, _ -> status.text = "$name action $id: ${v.text}"; true }
            column.addView(this)
        }
        val plain = InputType.TYPE_CLASS_TEXT
        box("URL", plain or InputType.TYPE_TEXT_VARIATION_URI, EditorInfo.IME_ACTION_GO, "http://")
        box("Password", plain or InputType.TYPE_TEXT_VARIATION_PASSWORD, EditorInfo.IME_ACTION_DONE)
        val web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.loadData("<input id=i autofocus placeholder=Web style='font-size:20px;width:90%' oninput='o.textContent=value'><p id=o>", "text/html", null)
        column.addView(web, LinearLayout.LayoutParams.MATCH_PARENT, dp(90))
        setContentView(column)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        status.text = "Opened ${intent.dataString}"
    }
}
