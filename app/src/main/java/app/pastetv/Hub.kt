package app.pastetv

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Log
import android.view.KeyEvent
import java.io.IOException
import java.net.Inet4Address
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

class App : Application() {
    lateinit var hub: Hub
        private set

    override fun onCreate() {
        super.onCreate()
        hub = Hub(this)
    }
}

val Context.hub: Hub get() = (applicationContext as App).hub

/**
 * Joins the web page, the keyboard and the setup screen. Android keeps the chosen keyboard running,
 * so the server lives as long as the process and needs no separate background service.
 */
class Hub(private val context: Context) : Tv {
    private val prefs = context.getSharedPreferences("pastetv", Context.MODE_PRIVATE)
    private val store = object : Store {
        override fun get(key: String): String? = prefs.getString(key, null)
        override fun put(key: String, value: String?) = prefs.edit().putString(key, value).apply()
    }
    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<() -> Unit>()

    val clips = Clips(store)
    val pairing = Pairing(store)

    /** Texts sent from the TV to the phone. Kept in memory only. */
    val fromTv = Clips(object : Store {
        override fun get(key: String): String? = null
        override fun put(key: String, value: String?) = Unit
    })
    override val site: String = BuildConfig.SITE.trimEnd('/')
    private val directory = Directory(site, store).also { d -> d.latest = { "${pairing.code} ${address()}" } }
    private val api = Api(this, clips, fromTv, pairing) { file ->
        try {
            context.assets.open("web/$file").use { it.readBytes() }
        } catch (e: IOException) {
            null
        }
    }
    private val server = HttpServer(api::handle)

    /** Set by the keyboard and the setup screen while they are alive. Main thread only. */
    var keyboard: PasteKeyboard? = null
    var setupVisible = false

    @Volatile
    override var field: Long? = null

    @Volatile
    override var keysOnly = false

    @Volatile
    override var app = ""

    init {
        try {
            server.start(8765..8775)
        } catch (e: IOException) {
            Log.e("PasteTV", "Server did not start", e)
        }
        context.getSystemService(ConnectivityManager::class.java).registerDefaultNetworkCallback(
            object : ConnectivityManager.NetworkCallback() {
                override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) = publish()
            },
        )
    }

    override val name: String
        get() = Settings.Global.getString(context.contentResolver, "device_name")?.takeIf { it.isNotBlank() } ?: Build.MODEL

    override val keyboardChosen: Boolean
        get() = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith(context.packageName + "/") == true

    /** The address to open in a browser, or null without a home network. */
    fun address(): String? {
        if (server.port == 0) return null
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val networks = listOfNotNull(cm.activeNetwork) + @Suppress("DEPRECATION") cm.allNetworks
        for (n in networks) {
            val caps = cm.getNetworkCapabilities(n) ?: continue
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
            val ip = cm.getLinkProperties(n)?.linkAddresses?.map { it.address }
                ?.firstOrNull { it is Inet4Address && it.isSiteLocalAddress } ?: continue
            return "http://${ip.hostAddress}:${server.port}"
        }
        return null
    }

    /** Tells the website where this TV is, if a website is set up. */
    fun publish(force: Boolean = false) = directory.update(pairing.code, address(), force)

    /** The address to show to people: the website when there is one, else this TV. */
    fun shownAddress(): String? = address()?.let { site.ifEmpty { it } }

    fun listen(l: () -> Unit) = listeners.add(l)
    fun unlisten(l: () -> Unit) = listeners.remove(l)

    override fun changed() {
        main.post { listeners.forEach { it() } }
    }

    override fun type(field: Long, text: String) = onMain { keyboard?.liveType(field, text) } ?: false

    override fun replace(field: Long, text: String) = onMain { keyboard?.replaceAll(field, text) } ?: false

    override val text: String?
        get() = if (this.field == null || keysOnly) null else onMain { keyboard?.boxText() }

    override fun action(action: String) = onMain { keyboard?.remoteAction(action) } ?: false

    override fun press(key: String) = onMain {
        val audio = context.getSystemService(AudioManager::class.java)
        fun volume(direction: Int) = audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        when (key) {
            "volume_up" -> volume(AudioManager.ADJUST_RAISE)
            "volume_down" -> volume(AudioManager.ADJUST_LOWER)
            "mute" -> volume(AudioManager.ADJUST_TOGGLE_MUTE)
            "play" -> for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                audio.dispatchMediaKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            }
            "home" -> context.startActivity(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            else -> return@onMain keyboard?.remoteKey(key) ?: false
        }
        true
    }

    override fun openLink(url: String): String? = onMain {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addCategory(Intent.CATEGORY_BROWSABLE)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val target = appFor(intent)
        target?.let(intent::setPackage)
        if (target == null) "no_app" else launch(intent)
    }

    private fun launch(intent: Intent): String? = when {
        // Android silently ignores background launches without this permission.
        Build.VERSION.SDK_INT >= 29 && !setupVisible && !Settings.canDrawOverlays(context) -> "needs_permission"
        else -> try {
            context.startActivity(intent)
            null
        } catch (e: ActivityNotFoundException) {
            "no_app"
        } catch (e: SecurityException) {
            "no_app"
        }
    }

    private val tvApps = TvApps(context)

    override fun apps() = tvApps.list()

    override fun picture(app: String) = tvApps.picture(app)

    override fun openApp(app: String): String? = onMain {
        val intent = tvApps.intent(app)
        if (intent == null) "no_app" else launch(intent)
    }

    /** The app that should open a link, or null when there is none. */
    private fun appFor(link: Intent): String? {
        val pm = context.packageManager
        // Google TV ships placeholder apps that only say "not supported".
        fun real(name: String?) = name?.takeUnless { it == "android" || "frameworkpackagestubs" in it }
        val host = link.data?.host.orEmpty().lowercase()
        val able = pm.queryIntentActivities(link, PackageManager.MATCH_ALL).mapNotNull { real(it.activityInfo.packageName) }
        // Stay in the app on screen if it can open the link, for example in another YouTube player.
        able.firstOrNull { it == app }?.let { return it }
        if (host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com")) {
            able.firstOrNull { it == YOUTUBE }?.let { return it }
        }
        return real(link.resolveActivity(pm)?.packageName) ?: able.firstOrNull()
    }

    /** Runs [block] on the main thread and waits, because text boxes may only be touched there. */
    private fun <T> onMain(block: () -> T): T {
        val task = FutureTask(block)
        main.post(task)
        return task.get(4, TimeUnit.SECONDS)
    }

    private companion object {
        const val YOUTUBE = "com.google.android.youtube.tv"
    }
}
