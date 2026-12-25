package io.github.xiaomibutton.remapper.runtime

import io.github.xiaomibutton.remapper.tr
import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.service.notification.Condition
import io.github.xiaomibutton.remapper.validateAction
import io.github.xiaomibutton.remapper.ActionKind
import io.github.xiaomibutton.remapper.ActionSpec
import io.github.xiaomibutton.remapper.ActionLibrary
import io.github.xiaomibutton.remapper.DeviceActions
import io.github.xiaomibutton.remapper.InteractionActions
import io.github.xiaomibutton.remapper.KeyMapInterop
import io.github.xiaomibutton.remapper.MediaActions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class ActionDispatcher(
    private val context: Context,
    private val notifications: SessionNotifications,
    private val helper: IInputHelper,
) : AutoCloseable {
    private val camera = context.getSystemService(CameraManager::class.java)
    private val torchStates = mutableMapOf<String, Boolean>()
    private val torchObserver = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { torchStates[cameraId] = enabled }
        override fun onTorchModeUnavailable(cameraId: String) { torchStates.remove(cameraId) }
    }
    private val listening = runCatching {
        camera?.registerTorchCallback(torchObserver, Handler(Looper.getMainLooper()))
    }.isSuccess

    override fun close() {
        if (listening) runCatching { camera?.unregisterTorchCallback(torchObserver) }
    }

    private val locked: Boolean get() = (context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false) ||
        (context.getSystemService(PowerManager::class.java)?.isInteractive != true)

    suspend fun perform(action: ActionSpec): String {
        validateAction(action)
        return when (action.kind) {
            ActionKind.NONE -> tr("Action du bouton désactivée")
            ActionKind.SEQUENCE -> error(tr("Les suites doivent être exécutées par la session active"))
            ActionKind.CATALOG -> {
                val id = action.value
                check(!ActionLibrary.isRetired(id)) { tr("Cette ancienne action demande des droits indisponibles via l’accessibilité. Choisissez une nouvelle action.") }
                val value = action.extra
                val entry = requireNotNull(ActionLibrary.find(id))
                when {
                    entry.requirement == KeyMapInterop.REQUIREMENT -> KeyMapInterop.trigger(context, value)
                    id.startsWith("flash.") -> flashlight(id, value)
                    id.startsWith("media.") || id.startsWith("volume.") || id.startsWith("ringer.") -> MediaActions.execute(context, id, value)
                    id.startsWith("keyboard.") || id.startsWith("input.") -> InteractionActions.execute(context, id, value)
                    id == "device.screenshot" -> {
                        check(!locked) { tr("Déverrouillez l’écran pour faire une capture.") }
                        shellAction(tr("Capture d’écran demandée")) { helper.deviceAction(id, value) }
                    }
                    id in ExpertDeviceActions.navigation -> shellAction(entry.title + tr(" : demandé")) { helper.deviceAction(id, value) }
                    else -> DeviceActions.execute(context, id, value) { intent, label -> launch(intent, label) }
                }
            }
            ActionKind.CAMERA -> {
                val secure = locked
                shellAction(if (secure) tr("Appareil photo sécurisé demandé") else tr("Appareil photo demandé")) { helper.openCamera(secure) }
            }
            ActionKind.APP -> {
                if (locked) {
                    val intent = context.packageManager.getLaunchIntentForPackage(action.value)
                        ?: error(tr("Cette app ou ce profil ne peut pas être lancé"))
                    launch(intent, tr("Application"))
                } else shellAction(tr("Lancement de l’application demandé")) { helper.openLauncherApp(action.value) }
            }
            ActionKind.FLASHLIGHT -> flashlight("flash.toggle", "")
            ActionKind.SILENT -> {
                val audio = checkNotNull(context.getSystemService(AudioManager::class.java))
                val silent = audio.ringerMode != AudioManager.RINGER_MODE_SILENT
                audio.ringerMode = if (silent) AudioManager.RINGER_MODE_SILENT else AudioManager.RINGER_MODE_NORMAL
                if (audio.ringerMode == AudioManager.RINGER_MODE_SILENT) tr("Sonnerie coupée") else tr("Sonnerie normale")
            }
            ActionKind.DND -> {
                val nm = checkNotNull(context.getSystemService(NotificationManager::class.java))
                check(nm.isNotificationPolicyAccessGranted) { tr("Accordez l’accès Ne pas déranger dans les paramètres Android") }
                // API 35+ gives each app its own rule. Another app's mode must not invert our toggle.
                val active = if (Build.VERSION.SDK_INT >= 35) nm.automaticZenRules.keys.any {
                    nm.getAutomaticZenRuleState(it) == Condition.STATE_TRUE
                } else nm.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL
                nm.setInterruptionFilter(if (active) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                if (active) tr("Ne pas déranger désactivé par l’app") else tr("Ne pas déranger activé par l’app")
            }
            ActionKind.URL -> {
                val uri = Uri.parse(action.value).normalizeScheme()
                require(uri.scheme in setOf("https", "http") && !uri.host.isNullOrBlank()) { tr("Choisissez une URL HTTP ou HTTPS") }
                val intent = Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)
                if (locked) launch(intent, tr("Lien web"))
                else shellAction(tr("Ouverture du lien demandée")) { helper.openWeb(uri.toString()) }
            }
            ActionKind.SETTINGS -> {
                require(action.value.startsWith("android.settings.")) { tr("Action de paramètres invalide") }
                val intent = Intent(action.value)
                check(intent.resolveActivity(context.packageManager) != null) { tr("Page de paramètres indisponible sur cet appareil") }
                if (locked) launch(intent, tr("Paramètres Android"))
                else shellAction(tr("Page de paramètres demandée")) { helper.openSettings(action.value) }
            }
            ActionKind.INTENT -> launch(userIntent(action.value), tr("Intent personnalisé"))
            ActionKind.SHORTCUT -> {
                if (action.extra.isBlank() || action.value.isBlank()) {
                    launch(userIntent(action.value.ifBlank { action.extra }), tr("Raccourci d’app"))
                } else {
                    val launcher = checkNotNull(context.getSystemService(LauncherApps::class.java))
                    check(launcher.hasShortcutHostPermission()) { tr("Android n’a pas accordé l’accès aux raccourcis") }
                    val user = Process.myUserHandle()
                    if (!locked && canLaunchActivity) {
                        launcher.startShortcut(action.value, action.extra, null, null, user)
                        tr("Lancement du raccourci demandé")
                    } else if (Build.VERSION.SDK_INT >= 31) {
                        val pending = launcher.getShortcutIntent(action.value, action.extra, null, user)
                            ?: error(tr("Ce raccourci n’est plus disponible"))
                        notifications.offer(tr("Raccourci d’app"), pending)
                    } else tr("Ouvrez l’app pour lancer ce raccourci sur cette version d’Android")
                }
            }
            ActionKind.QUICK_TILE -> shellAction(
                (action.label.ifBlank { tr("Tuile du centre de contrôle") }) + tr(" : demandé")
            ) { helper.clickQuickTile(action.value) }
            ActionKind.SHELL -> error(tr("Cette ancienne action exécute une commande shell. Choisissez une action prise en charge."))
        }
    }

    private fun flashlight(operation: String, value: String): String {
        val flash = checkNotNull(camera) { tr("Service de l’appareil photo indisponible") }
        val id = torchStates.keys.firstOrNull {
            flash.getCameraCharacteristics(it)[CameraCharacteristics.LENS_FACING] == CameraCharacteristics.LENS_FACING_BACK
        } ?: torchStates.keys.firstOrNull() ?: error(tr("Lampe torche indisponible ou appareil photo utilisé"))
        if (operation == "flash.strength") {
            if (Build.VERSION.SDK_INT < 33) error(tr("Le réglage d’intensité nécessite Android 13+"))
            val maximum = flash.getCameraCharacteristics(id)[CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL] ?: 1
            check(maximum > 1) { tr("Ce flash a une intensité fixe") }
            val strength = (1 + (maximum - 1) * (value.toInt() - 1) / 99).coerceIn(1, maximum)
            flash.turnOnTorchWithStrengthLevel(id, strength)
            torchStates[id] = true
            return tr("Lampe torche au niveau {0} sur {1}", strength, maximum)
        }
        val enable = when (operation) {
            "flash.on" -> true
            "flash.off" -> false
            else -> !torchStates.getValue(id)
        }
        flash.setTorchMode(id, enable)
        torchStates[id] = enable
        return if (enable) tr("Lampe torche allumée") else tr("Lampe torche éteinte")
    }

    private fun userIntent(encoded: String): Intent {
        val intent = Intent.parseUri(encoded, Intent.URI_INTENT_SCHEME)
        // Strip all imported grant/task flags. The chosen intent always runs as the ordinary app UID.
        intent.flags = 0
        intent.selector = null
        intent.clipData = null
        require(intent.data?.scheme != "file") { tr("Les URI file ne sont pas pris en charge") }
        return intent
    }

    private suspend fun shellAction(label: String, send: () -> String): String {
        val result = withContext(Dispatchers.IO) { send() }
        check(!result.startsWith("Error:")) { result.removePrefix("Error:").trim() }
        return label
    }

    private val canLaunchActivity: Boolean get() = RemapperRuntime.uiVisible || ButtonAccessibilityService.connected != null

    private fun launch(intent: Intent, label: String): String {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!locked && canLaunchActivity) {
            try {
                (ButtonAccessibilityService.connected ?: context).startActivity(intent)
                return tr("Lancement demandé : {0}", label)
            } catch (_: SecurityException) {
                // Firmware can require an explicit notification tap from the background.
            }
        }
        // Direct activity PendingIntent lets System UI apply normal keyguard and BAL rules.
        val pending = PendingIntent.getActivity(context, 3, intent, SessionNotifications.FLAGS)
        return notifications.offer(label, pending)
    }

    @Suppress("DEPRECATION")
    fun haptic() {
        val vibrator = context.getSystemService(Vibrator::class.java) ?: return
        val feedback = VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE)
        if (Build.VERSION.SDK_INT >= 33) vibrator.vibrate(feedback,
            VibrationAttributes.createForUsage(VibrationAttributes.USAGE_HARDWARE_FEEDBACK))
        else vibrator.vibrate(feedback)
    }
}
