package io.github.xiaomibutton.remapper.runtime

import io.github.xiaomibutton.remapper.tr
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

internal class SessionNotifications(private val context: Context) {
    private val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))

    fun createChannels() {
        manager.createNotificationChannels(listOf(
            NotificationChannel(SESSION, tr("Personnalisation du bouton"), NotificationManager.IMPORTANCE_LOW),
            NotificationChannel(ACTIONS, tr("Actions du bouton et rappels"), NotificationManager.IMPORTANCE_DEFAULT),
        ))
    }

    fun session(detail: String, testing: Boolean): Notification {
        val stop = Intent(context, StopRemappingReceiver::class.java)
        if (testing) stop.action = StopRemappingReceiver.STOP_TEST
        val stopAction = PendingIntent.getBroadcast(context, 2, stop, FLAGS)
        return Notification.Builder(context, SESSION)
            .setSmallIcon(android.R.drawable.ic_menu_preferences)
            .setContentTitle("TennoDuo")
            .setContentText(detail)
            .setContentIntent(openApp())
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setOngoing(true)
            .addAction(
                Notification.Action.Builder(
                        null, if (testing) tr("Arrêter le test") else tr("Arrêter"), stopAction)
                    .build())
            .build()
    }

    fun clearSession() = manager.cancel(SESSION_ID)

    fun offer(label: String, pending: PendingIntent): String {
        check(manager.areNotificationsEnabled() &&
            manager.getNotificationChannel(ACTIONS)?.importance != NotificationManager.IMPORTANCE_NONE) {
            tr("Activez les notifications d’actions du bouton pour ouvrir cette action en arrière-plan.")
        }
        manager.notify(ACTION_ID, Notification.Builder(context, ACTIONS)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle(label)
            .setContentText(tr("Appuyez pour ouvrir"))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setVisibility(Notification.VISIBILITY_PRIVATE)
            .build())
        return tr("Touchez la notification pour ouvrir {0}", label)
    }

    fun clearOffer() = manager.cancel(ACTION_ID)

    private fun openApp(): PendingIntent? = context.packageManager.getLaunchIntentForPackage(context.packageName)?.let {
        PendingIntent.getActivity(context, 1, it, FLAGS)
    }

    companion object {
        const val SESSION_ID = 689
        const val FLAGS = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        private const val ACTION_ID = 690
        private const val SESSION = "remap_session"
        private const val ACTIONS = "remap_actions"
    }
}
