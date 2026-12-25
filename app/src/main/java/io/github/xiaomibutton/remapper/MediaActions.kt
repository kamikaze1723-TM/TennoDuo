package io.github.xiaomibutton.remapper

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.MediaPlayer
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.service.notification.Condition
import android.service.notification.NotificationListenerService
import android.view.KeyEvent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android binds this optional service only after the user grants notification access. */
class MediaSessionListener : NotificationListenerService() {
    override fun onNotificationPosted(sbn: android.service.notification.StatusBarNotification) {
        io.github.xiaomibutton.remapper.backscreen.dashboard.DashboardAlerts.posted(this, sbn)
    }

    override fun onNotificationRemoved(sbn: android.service.notification.StatusBarNotification) {
        io.github.xiaomibutton.remapper.backscreen.dashboard.forgetDismissal(sbn.key)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        current = this
    }

    override fun onListenerDisconnected() {
        if (current === this) current = null
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    companion object {
        @Volatile internal var current: MediaSessionListener? = null
            private set
    }
}

internal object MediaActions {
    private val ACCESS get() = tr("Accès aux notifications")
    private val POLICY get() = tr("Accès Ne pas déranger")
    private val RINGER get() = tr("Sonnerie et Ne pas déranger")
    private val DURATION get() = tr("Secondes (1–3600)")

    private data class Transport(val id: String, val label: String, val code: Int)
    private val controls by ParLangue { listOf(
        Transport("toggle", tr("Lecture ou pause"), KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE),
        Transport("play", tr("Lecture"), KeyEvent.KEYCODE_MEDIA_PLAY),
        Transport("pause", tr("Pause"), KeyEvent.KEYCODE_MEDIA_PAUSE),
        Transport("next", tr("Piste suivante"), KeyEvent.KEYCODE_MEDIA_NEXT),
        Transport("previous", tr("Piste précédente"), KeyEvent.KEYCODE_MEDIA_PREVIOUS),
        Transport("forward", tr("Avance rapide"), KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
        Transport("rewind", tr("Retour rapide"), KeyEvent.KEYCODE_MEDIA_REWIND),
        Transport("stop", tr("Arrêter la lecture"), KeyEvent.KEYCODE_MEDIA_STOP),
    ) }

    private data class Stream(val id: String, val label: String, val type: Int?)
    private val streams by ParLangue { listOf(
        Stream("auto", tr("Flux actuel"), null), Stream("music", tr("Média"), AudioManager.STREAM_MUSIC),
        Stream("ring", tr("Sonnerie"), AudioManager.STREAM_RING), Stream("notification", tr("Notification"), AudioManager.STREAM_NOTIFICATION),
        Stream("alarm", tr("Alarme"), AudioManager.STREAM_ALARM), Stream("system", "Système", AudioManager.STREAM_SYSTEM),
        Stream("call", tr("Appel"), AudioManager.STREAM_VOICE_CALL), Stream("dtmf", tr("Tonalités"), AudioManager.STREAM_DTMF),
        Stream("accessibility", tr("Accessibilité"), AudioManager.STREAM_ACCESSIBILITY),
    ) }
    private val adjustments = mapOf("up" to AudioManager.ADJUST_RAISE, "down" to AudioManager.ADJUST_LOWER,
        "increase_stream" to AudioManager.ADJUST_RAISE, "decrease_stream" to AudioManager.ADJUST_LOWER,
        "mute" to AudioManager.ADJUST_MUTE, "unmute" to AudioManager.ADJUST_UNMUTE, "toggle" to AudioManager.ADJUST_TOGGLE_MUTE)
    private val volumeOptions by ParLangue { streams.flatMap { listOf(it.id to tr("{0} · avec panneau", it.label), "${it.id}.quiet" to tr("{0} · sans panneau", it.label)) } }
    private val modes = mapOf("normal" to AudioManager.RINGER_MODE_NORMAL, "vibrate" to AudioManager.RINGER_MODE_VIBRATE,
        "silent" to AudioManager.RINGER_MODE_SILENT)
    private val dnd = mapOf("priority" to NotificationManager.INTERRUPTION_FILTER_PRIORITY,
        "alarms" to NotificationManager.INTERRUPTION_FILTER_ALARMS, "none" to NotificationManager.INTERRUPTION_FILTER_NONE)
    private val dndChoices by ParLangue { listOf("priority" to tr("Priorités uniquement"), "alarms" to tr("Alarmes uniquement"), "none" to tr("Silence total")) }

    val actions by ParLangue { buildList {
        for (c in controls) {
            add(CatalogAction("media.${c.id}", c.label, tr("Média")))
            add(CatalogAction("media.app.${c.id}", tr("{0} dans une app", c.label), tr("Média"), ActionParameter.APP, ACCESS))
        }
        for ((key, label) in listOf("step_forward" to tr("Avancer"), "step_back" to tr("Reculer"))) {
            add(CatalogAction("media.$key", label, tr("Média"), ActionParameter.NUMBER, ACCESS, hint = DURATION))
            add(CatalogAction("media.app.$key", tr("{0} dans une app", label), tr("Média"), ActionParameter.APP_NUMBER, ACCESS, hint = DURATION))
        }
        add(CatalogAction("media.sound", tr("Lire un fichier audio"), tr("Média"), ActionParameter.AUDIO))
        add(CatalogAction("media.ringtone", tr("Jouer une sonnerie"), tr("Média"), ActionParameter.RINGTONE))
        add(CatalogAction("media.stop_sound", tr("Arrêter le son de l’app"), tr("Média")))
        add(CatalogAction("media.notification_all", tr("Effacer les notifications"), tr("Notifications"), requirement = ACCESS))
        add(CatalogAction("media.notification_latest", tr("Effacer la dernière notification"), tr("Notifications"), requirement = ACCESS))
        for ((id, title) in listOf("up" to tr("Augmenter le volume"), "down" to tr("Diminuer le volume"), "mute" to tr("Couper le son"),
            "unmute" to tr("Rétablir le son"), "toggle" to tr("Basculer le son"))) {
            add(CatalogAction("volume.$id", title, tr("Volume"), ActionParameter.CHOICE, choices = volumeOptions))
        }
        val namedStreams = volumeOptions.filterNot { it.first.substringBefore('.') == "auto" }
        for ((id, title) in listOf("increase_stream" to tr("Augmenter un flux de volume"), "decrease_stream" to tr("Diminuer un flux de volume"))) {
            add(CatalogAction("volume.$id", title, tr("Volume"), ActionParameter.CHOICE, choices = namedStreams))
        }
        add(CatalogAction("volume.panel", tr("Afficher le panneau du volume"), tr("Volume")))
        add(CatalogAction("volume.mic_mute", tr("Couper le micro"), tr("Volume")))
        add(CatalogAction("volume.mic_unmute", tr("Réactiver le micro"), tr("Volume")))
        add(CatalogAction("volume.mic_toggle", tr("Basculer le micro"), tr("Volume")))
        add(CatalogAction("ringer.set", tr("Définir le mode de sonnerie"), RINGER, ActionParameter.CHOICE, POLICY,
            listOf("normal" to tr("Normal"), "vibrate" to tr("Vibrer"), "silent" to tr("Silencieux"))))
        add(CatalogAction("ringer.cycle", tr("Alterner normal, vibreur et silencieux"), RINGER, requirement = POLICY))
        add(CatalogAction("ringer.vibrate_ring", tr("Alterner vibreur et sonnerie"), RINGER))
        add(CatalogAction("ringer.dnd_toggle", tr("Basculer le mode Ne pas déranger"), RINGER, ActionParameter.CHOICE, POLICY, dndChoices))
        add(CatalogAction("ringer.dnd_enable", tr("Activer le mode Ne pas déranger"), RINGER, ActionParameter.CHOICE, POLICY, dndChoices))
        add(CatalogAction("ringer.dnd_disable", tr("Désactiver Ne pas déranger (de l’app)"), RINGER, requirement = POLICY))
    } }

    /** Package and document restrictions are checked by the shared import/save validator. */
    fun validate(id: String, value: String) {
        if (id.endsWith(".step_forward") || id.endsWith(".step_back")) {
            val seconds = value.substringAfterLast('|').toIntOrNull()
            require(seconds != null && seconds in 1..3600) { DURATION }
        }
    }

    suspend fun execute(context: Context, id: String, value: String): String {
        validate(id, value)
        return when {
            id == "media.notification_all" || id == "media.notification_latest" -> dismiss(context, id.endsWith("_all"))
            id == "media.sound" || id == "media.ringtone" -> withContext(Dispatchers.IO) {
                playSound(context.applicationContext, Uri.parse(value), id == "media.ringtone")
                }
            id == "media.stop_sound" -> {
                stopSound()
                tr("Son de l’app arrêté")
            }
            id.startsWith("media.") -> transport(context, id, value)
            id.startsWith("volume.") -> volume(context, id.removePrefix("volume."), value)
            id.startsWith("ringer.dnd_") ->
                doNotDisturb(context, id.removePrefix("ringer.dnd_"), value)
            id.startsWith("ringer.") -> ringer(context, id.removePrefix("ringer."), value)
            else -> error(tr("Action audio inconnue"))
        }
    }

    private fun listenerComponent(context: Context) = ComponentName(context, MediaSessionListener::class.java)
    private fun requireAccess(context: Context) {
        check(checkNotNull(context.getSystemService(NotificationManager::class.java))
            .isNotificationListenerAccessGranted(listenerComponent(context))) { tr("Activez l’accès aux notifications dans les paramètres") }
    }
    private fun dismiss(context: Context, all: Boolean): String {
        requireAccess(context)
        val listener = checkNotNull(MediaSessionListener.current) { tr("En attente de la connexion du lecteur de notifications") }
        val visible = listener.activeNotifications.orEmpty().filter { it.isClearable }
        if (visible.isEmpty()) return tr("Aucune notification à effacer")
        val keys = if (all) visible else listOf(visible.maxBy { it.postTime })
        keys.forEach { listener.cancelNotification(it.key) }
        return tr("Suppression de {0} notification(s) demandée", keys.size)
    }

    @SuppressLint("MissingPermission") // Enabled notification listener is the documented alternative.
    private fun controller(context: Context, pkg: String?): MediaController {
        requireAccess(context)
        val sessions = checkNotNull(context.getSystemService(MediaSessionManager::class.java)).getActiveSessions(listenerComponent(context))
        return checkNotNull(sessions.firstOrNull { pkg == null || it.packageName == pkg }) {
            if (pkg == null) tr("Aucune lecture en cours") else tr("Ouvrez l’app choisie et lancez une lecture")
        }
    }

    private fun transport(context: Context, id: String, value: String): String {
        val targeted = id.startsWith("media.app.")
        val op = id.substringAfterLast('.')
        val pkg = if (targeted) value.substringBefore('|') else null
        if (op == "step_forward" || op == "step_back") {
            val player = controller(context, pkg)
            val state = checkNotNull(player.playbackState) { tr("Le lecteur n’indique pas son état") }
            check(state.actions and PlaybackState.ACTION_SEEK_TO != 0L && state.position >= 0) {
                tr("Cette lecture ne permet pas d’avancer ou de reculer")
            }
            val total = player.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
            val elapsed = if (state.state == PlaybackState.STATE_PLAYING && state.lastPositionUpdateTime > 0) {
                ((SystemClock.elapsedRealtime() - state.lastPositionUpdateTime).coerceAtLeast(0) * state.playbackSpeed).toLong()
            } else 0L
            val seconds = value.substringAfterLast('|').toInt() * (if (op == "step_forward") 1 else -1)
            player.transportControls.seekTo(seekPosition(state.position, elapsed, seconds, total))
            return tr("Déplacement demandé à {0}", player.packageName)
        }
        val command = checkNotNull(controls.find { it.id == op }) { tr("Commande multimédia inconnue") }
        val time = SystemClock.uptimeMillis()
        val down = KeyEvent(time, time, KeyEvent.ACTION_DOWN, command.code, 0)
        val up = KeyEvent.changeAction(down, KeyEvent.ACTION_UP)
        if (pkg != null) {
            val player = controller(context, pkg)
            val handled = player.dispatchMediaButtonEvent(down)
            val released = player.dispatchMediaButtonEvent(up)
            check(handled && released) { tr("La lecture choisie a refusé : {0}", command.label.lowercase()) }
        } else {
            val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
            audio.dispatchMediaKeyEvent(down)
            audio.dispatchMediaKeyEvent(up)
        }
        return tr("{0} : demandé", command.label)
    }

    internal fun seekPosition(position: Long, elapsed: Long, seconds: Int, duration: Long): Long {
        val limit = if (duration > 0) duration else Long.MAX_VALUE
        val start = position.coerceIn(0L, limit)
        val current = start + elapsed.coerceIn(-start, limit - start)
        return current + (seconds * 1000L).coerceIn(-current, limit - current)
    }

    @Suppress("DEPRECATION")
    private fun volume(context: Context, op: String, value: String): String {
        val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
        if (op.startsWith("mic_")) {
            val muted =
                when (op) {
                    "mic_mute" -> true
                    "mic_unmute" -> false
                    "mic_toggle" -> !audio.isMicrophoneMute
                    else -> error(tr("Action de micro inconnue"))
                }
            audio.isMicrophoneMute = muted
            check(audio.isMicrophoneMute == muted) { tr("Android ou l’interrupteur de confidentialité du micro a conservé le réglage actuel") }
            return if (muted) tr("Micro coupé") else tr("Micro réactivé")
        }
        if (op == "panel") {
            audio.adjustVolume(AudioManager.ADJUST_SAME, AudioManager.FLAG_SHOW_UI)
            return tr("Panneau du volume demandé")
        }
        check(!audio.isVolumeFixed) { tr("L’appareil utilise un volume fixe") }
        val direction = checkNotNull(adjustments[op])
        val stream = streams.first { it.id == value.substringBefore('.') }
        val flags = if (value.endsWith(".quiet")) 0 else AudioManager.FLAG_SHOW_UI
        try {
            if (stream.type == null) audio.adjustVolume(direction, flags) else audio.adjustStreamVolume(stream.type, direction, flags)
        } catch (e: SecurityException) {
            throw IllegalStateException(tr("Android a limité ce changement de volume. Vérifiez l’accès Ne pas déranger et le flux choisi."), e)
        }
        return tr("Réglage demandé : {0}", stream.label)
    }

    private fun ringer(context: Context, op: String, value: String): String {
        val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
        val next = when (op) {
            "set" -> checkNotNull(modes[value])
            "cycle" -> when (audio.ringerMode) {
                AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
                AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
                else -> AudioManager.RINGER_MODE_NORMAL
            }
            "vibrate_ring" -> if (audio.ringerMode == AudioManager.RINGER_MODE_VIBRATE) AudioManager.RINGER_MODE_NORMAL else AudioManager.RINGER_MODE_VIBRATE
            else -> error(tr("Mode de sonnerie inconnu"))
        }
        try { audio.ringerMode = next } catch (e: SecurityException) {
            throw IllegalStateException(tr("Android exige l’accès Ne pas déranger pour changer ce mode de sonnerie"), e)
        }
        check(audio.ringerMode == next) { tr("Android a conservé le mode de sonnerie actuel") }
        return tr("Sonnerie : {0}", modes.entries.first { it.value == next }.key)
    }

    private fun doNotDisturb(context: Context, op: String, value: String): String {
        val manager = checkNotNull(context.getSystemService(NotificationManager::class.java))
        check(manager.isNotificationPolicyAccessGranted) { tr("Accordez l’accès Ne pas déranger dans les paramètres") }
        val on = if (Build.VERSION.SDK_INT >= 35) manager.automaticZenRules.keys.any {
            manager.getAutomaticZenRuleState(it) == Condition.STATE_TRUE
        } else manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
        val enable =
            when (op) {
                "enable" -> true
                "disable" -> false
                "toggle" -> !on
                else -> error(tr("Action Ne pas déranger inconnue"))
            }
        manager.setInterruptionFilter(if (enable) checkNotNull(dnd[value]) else NotificationManager.INTERRUPTION_FILTER_ALL)
        return if (enable) tr("Ne pas déranger activé par l’app") else tr("Ne pas déranger désactivé par l’app")
    }

    private var sound: MediaPlayer? = null
    @Synchronized private fun stopSound() {
        sound?.release()
        sound = null
    }

    @Synchronized private fun playSound(context: Context, uri: Uri, ringtone: Boolean): String {
        val next = MediaPlayer()
        try {
            next.setAudioAttributes(AudioAttributes.Builder()
                .setUsage(if (ringtone) AudioAttributes.USAGE_NOTIFICATION_RINGTONE else AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            next.setDataSource(context, uri)
            next.prepare()
            next.setOnCompletionListener { finished -> synchronized(this) { if (sound === finished) stopSound() } }
            next.setOnErrorListener { failed, _, _ ->
                synchronized(this) { if (sound === failed) stopSound() }
                true
            }
            stopSound()
            sound = next
            next.start()
        } catch (e: Exception) {
            if (sound === next) sound = null
            next.release()
            throw IllegalStateException(tr("Lecture impossible. Choisissez à nouveau le fichier ou la sonnerie."), e)
        }
        return tr("Son en cours de lecture")
    }
}
