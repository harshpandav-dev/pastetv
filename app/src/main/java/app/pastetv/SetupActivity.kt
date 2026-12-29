package app.pastetv

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.LinearLayout.LayoutParams
import android.widget.TextView
import android.widget.Toast
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/** First-run steps, and the code that connects a phone or PC. */
class SetupActivity : Activity() {
    private lateinit var enable: TextView
    private lateinit var choose: TextView
    private lateinit var overlay: TextView
    private lateinit var visit: TextView
    private lateinit var address: TextView
    private lateinit var codeLabel: TextView
    private lateinit var code: TextView
    private lateinit var devices: TextView
    private lateinit var qr: ImageView
    private lateinit var change: TextView
    private lateinit var local: TextView
    private var sure = false
    private val forget = Runnable { sure = false; show() }
    private var qrText: String? = null
    private val update: () -> Unit = { show() }
    private val tick = object : Runnable {
        override fun run() {
            show()
            qr.postDelayed(this, 2_000)
        }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val left = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        left.addView(label(getString(R.string.app_name), 14f, R.color.muted))
        left.addView(label(getString(R.string.setup_title), 26f), space(4))
        enable = step(left, 24) { launch(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) }
        choose = step(left, 8) { getSystemService(InputMethodManager::class.java).showInputMethodPicker() }
        overlay = step(left, 8) {
            launch(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        devices = label("", 14f, R.color.muted)
        left.addView(devices, space(20))
        change = step(left, 8) {
            // Ask once more, because every phone has to pair again afterwards.
            if (!sure) {
                sure = true
                qr.postDelayed(forget, 5_000)
            } else {
                qr.removeCallbacks(forget)
                sure = false
                hub.pairing.changeCode()
                hub.publish()
            }
            show()
        }

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        qr = ImageView(this).apply { contentDescription = getString(R.string.setup_qr) }
        right.addView(qr, LayoutParams(dp(170), dp(170)))
        visit = label(getString(R.string.setup_visit), 14f, R.color.muted)
        visit.gravity = Gravity.CENTER
        right.addView(visit, space(14))
        address = label("", 22f)
        right.addView(address, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        codeLabel = label(getString(R.string.setup_code), 14f, R.color.muted)
        right.addView(codeLabel, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(10) })
        code = label("", 38f).apply { letterSpacing = 0.08f }
        right.addView(code, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        local = label("", 13f, R.color.muted)
        right.addView(local, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))

        setContentView(
            LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(48), dp(27), dp(48), dp(27))
                addView(left, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1.15f).apply { marginEnd = dp(48) })
                addView(right, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
            },
        )
        enable.requestFocus()
    }

    override fun onStart() {
        super.onStart()
        hub.setupVisible = true
        hub.publish(force = true)
        hub.listen(update)
        tick.run()
    }

    override fun onStop() {
        hub.setupVisible = false
        hub.unlisten(update)
        qr.removeCallbacks(tick)
        super.onStop()
    }

    private fun show() {
        val imm = getSystemService(InputMethodManager::class.java)
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        mark(enable, R.string.setup_enable, enabled)
        mark(choose, R.string.setup_select, hub.keyboardChosen)
        mark(overlay, R.string.setup_overlay, Settings.canDrawOverlays(this))
        val n = hub.pairing.deviceCount()
        devices.text = if (n == 0) getString(R.string.setup_devices_none) else resources.getQuantityString(R.plurals.setup_devices, n, n)

        change.text = getString(if (sure) R.string.setup_change_sure else R.string.setup_change)

        val url = hub.address()
        val now = hub.pairing.code
        val ready = if (url != null) View.VISIBLE else View.INVISIBLE
        listOf(qr, address, codeLabel, code, local).forEach { it.visibility = ready }
        visit.text = getString(if (url == null) R.string.setup_no_network else R.string.setup_visit)
        if (url == null) return
        val here = url.removePrefix("http://")
        address.text = if (hub.site.isEmpty()) here else hub.site.substringAfter("://")
        local.text = if (hub.site.isEmpty()) "" else getString(R.string.setup_offline, here)
        code.text = getString(R.string.setup_code_format, now.take(4), now.drop(4))
        // The part after "#" stays in the phone's browser and is never sent to the website.
        val link = if (hub.site.isEmpty()) "$url/#$now" else "${hub.site}/#$now/${Uri.encode(hub.name)}"
        if (link != qrText) {
            qr.setImageBitmap(qrCode(link))
            qrText = link
        }
    }

    private fun mark(view: TextView, title: Int, done: Boolean) {
        val state = getString(if (done) R.string.setup_done else R.string.setup_needed)
        view.text = getString(R.string.setup_step_format, getString(title), state)
        view.setCompoundDrawablesRelativeWithIntrinsicBounds(if (done) R.drawable.dot_done else R.drawable.dot_todo, 0, 0, 0)
    }

    private fun step(parent: LinearLayout, top: Int, click: () -> Unit) = button("", 15f).apply {
        isFocusable = true
        isFocusableInTouchMode = false
        setPadding(dp(14), dp(10), dp(14), dp(10))
        compoundDrawablePadding = dp(12)
        setOnClickListener { click() }
        parent.addView(this, space(top))
    }

    private fun space(top: Int) = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = dp(top) }

    private fun launch(intent: Intent) {
        try {
            startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.setup_no_screen, Toast.LENGTH_LONG).show()
        }
    }

    private fun qrCode(text: String): Bitmap {
        val size = dp(170)
        val bits = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, mapOf(EncodeHintType.MARGIN to 2))
        val pixels = IntArray(size * size) { if (bits[it % size, it / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
