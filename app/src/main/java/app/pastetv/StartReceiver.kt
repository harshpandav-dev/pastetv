package app.pastetv

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts the app, and with it the server, after an update or a restart of the TV. Android starts the
 * keyboard itself only when the next window opens, which can take a long time on a TV.
 */
class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        context.hub.publish()
    }
}
