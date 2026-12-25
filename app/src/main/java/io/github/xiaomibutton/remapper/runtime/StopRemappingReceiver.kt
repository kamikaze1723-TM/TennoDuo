package io.github.xiaomibutton.remapper.runtime

import io.github.xiaomibutton.remapper.tr
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives the private Stop action from the status notification. */
class StopRemappingReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == STOP_TEST) RemapperRuntime.endTest()
        else RemapperRuntime.stop(context, tr("Personnalisation arrêtée depuis la notification."))
    }

    companion object {
        internal const val STOP_TEST = "io.github.xiaomibutton.remapper.STOP_TEST"
    }
}
