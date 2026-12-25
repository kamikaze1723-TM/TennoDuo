package io.github.xiaomibutton.remapper

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.telecom.TelecomManager
import android.telephony.SmsManager
import android.widget.Toast
import io.github.xiaomibutton.remapper.backscreen.core.KeeperService
import io.github.xiaomibutton.remapper.backscreen.mirror.MirrorSettings
import io.github.xiaomibutton.remapper.runtime.ButtonAccessibilityService
import io.github.xiaomibutton.remapper.runtime.ExpertDeviceActions
import io.github.xiaomibutton.remapper.runtime.UiActions
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject

internal object DeviceActions {
    private val WRITE get() = tr("Modifier les paramètres système")
    private val PANEL get() = tr("À confirmer dans les paramètres Android")
    private val ACCESS get() = tr("Accessibilité")
    private val PER_PHONE get() = tr("Autorisations du téléphone")
    private val MAP get() = tr("Associations")
    private val DISPLAY get() = tr("Affichage")
    private val NAV get() = tr("Navigation")
    private val DEVICE get() = tr("Appareil")
    private val CONNECT get() = tr("Connectivité")
    private val BACK_SCREEN get() = tr("Écran arrière")
    private val slots by ParLangue { listOf("toggle" to tr("Basculer"), "on" to tr("Activer"), "off" to tr("Désactiver")) }
    private val verbes by ParLangue { mapOf("pause" to tr("Suspendre"), "resume" to tr("Reprendre"), "toggle" to tr("Basculer"),
        "enable" to tr("Activer"), "disable" to tr("Désactiver")) }
    private val rotationChoices = listOf("0" to "0°", "1" to "90°", "2" to "180°", "3" to "270°")
    val actions by ParLangue { buildList {
        fun action(id: String, title: String, group: String, parameter: ActionParameter = ActionParameter.NONE,
                   requirement: String = "", choices: List<Pair<String, String>> = emptyList(), hint: String = "") {
            add(CatalogAction(id, title, group, parameter,
                if (id in ExpertDeviceActions.navigation) "" else requirement, choices, hint))
        }
        fun toggles(id: String, label: String, group: String, requirement: String) {
            for ((verb, title) in slots) action("$id.$verb", tr("{0} {1}", title.minuscule(), label).majuscule(), group, requirement = requirement)
        }
        for ((key, name) in listOf("wifi" to tr("le Wi-Fi"), "bluetooth" to tr("le Bluetooth"), "data" to tr("les données mobiles"),
            "airplane" to tr("le mode avion"), "nfc" to tr("le NFC"))) toggles("radio.$key", name, CONNECT, PANEL)
        toggles("radio.hotspot", tr("le point d’accès Wi-Fi"), CONNECT, tr("Android 16+ · autorisation de partage de connexion"))
        toggles("display.auto", tr("la luminosité automatique"), DISPLAY, WRITE)
        toggles("display.rotate", tr("la rotation automatique"), DISPLAY, WRITE)
        toggles("display.night", tr("l’éclairage nocturne"), DISPLAY, PANEL)
        action("display.brighter", tr("Augmenter la luminosité"), DISPLAY, ActionParameter.NUMBER, WRITE, hint = tr("Variation en pourcentage (1–100)"))
        action("display.dimmer", tr("Diminuer la luminosité"), DISPLAY, ActionParameter.NUMBER, WRITE, hint = tr("Variation en pourcentage (1–100)"))
        action("display.portrait", tr("Passer en portrait"), DISPLAY, requirement = WRITE)
        action("display.landscape", tr("Passer en paysage"), DISPLAY, requirement = WRITE)
        action("display.orientation", tr("Définir l’orientation de l’écran"), DISPLAY, ActionParameter.CHOICE, WRITE, rotationChoices)
        action("display.cycle", tr("Alterner les orientations"), DISPLAY, requirement = WRITE)
        for ((id, name) in listOf("back" to tr("Retour"), "home" to tr("Aller à l’accueil"), "recents" to tr("Ouvrir les apps récentes"),
            "last" to tr("Revenir à la dernière app"), "split" to tr("Basculer l’écran partagé"))) action("nav.$id", name, NAV, requirement = ACCESS)
        action("nav.menu", tr("Ouvrir le menu de l’app"), NAV)
        action("nav.all_apps", tr("Ouvrir toutes les apps"), NAV)
        action("nav.headset", tr("Appuyer sur le bouton du casque"), NAV)
        val direction = listOf("up" to tr("Haut"), "down" to tr("Bas"), "left" to tr("Gauche"), "right" to tr("Droite"), "center" to tr("Sélectionner"))
        action("nav.dpad", tr("Envoyer une touche de navigation"), NAV, ActionParameter.CHOICE, choices = direction)
        for ((key, title) in listOf("shortcut" to tr("Lancer le raccourci d’accessibilité"), "button" to tr("Appuyer sur le bouton d’accessibilité"),
            "choose" to tr("Choisir une action du bouton d’accessibilité"))) {
            action("a11y.$key", title, tr("Interface"), requirement = ACCESS, hint = tr("Nécessite Android 12 ou plus récent."))
        }
        for ((id, label) in listOf("notifications" to tr("Ouvrir les notifications"), "quick" to tr("Ouvrir les réglages rapides"),
            "collapse" to tr("Fermer le volet de notifications"))) action("shade.$id", label, tr("Interface"), requirement = ACCESS)
        action("shade.toggle_notifications", tr("Basculer le volet de notifications"), tr("Interface"), requirement = UiActions.REQUIREMENT)
        action("shade.toggle_quick", tr("Basculer les réglages rapides"), tr("Interface"), requirement = UiActions.REQUIREMENT)
        action("device.screenshot", tr("Prendre une capture d’écran"), tr("Actions du bouton"))
        action("device.lock", tr("Verrouiller l’écran"), DEVICE, requirement = ACCESS)
        action("device.power_menu", tr("Afficher le menu Marche/Arrêt"), DEVICE, requirement = ACCESS)
        action("device.controls", tr("Ouvrir les commandes des appareils"), DEVICE, requirement = ACCESS)
        action("device.secure_lock", tr("Verrouiller l’appareil de façon sécurisée"), DEVICE, requirement = tr("Administrateur de l’appareil (verrouillage uniquement)"))
        action(
            "backscreen.pin_crop",
            tr("Recadrer l’écran avant vers l’arrière"),
            BACK_SCREEN,
            requirement = tr("Service d’accessibilité facultatif"))
        action("backscreen.quick_switch", "Quick Switch", BACK_SCREEN, requirement = tr("Transfert et Shizuku"))
        action("backscreen.wallpaper.toggle", tr("Basculer le fond de l’écran arrière"), BACK_SCREEN, requirement = "Shizuku")
        action("apps.assistant", tr("Ouvrir l’assistant"), tr("Apps"))
        action("apps.voice", tr("Ouvrir l’assistant vocal"), tr("Apps"))
        action("apps.details", tr("Ouvrir les infos d’une app"), tr("Apps"), ActionParameter.APP)
        action("intent.broadcast", tr("Envoyer un broadcast Android"), tr("Automatisation"), ActionParameter.TEXT, hint = tr("URI d’intent Android explicite, avec un paquet ou un composant"))
        action("intent.service", tr("Démarrer un service Android"), tr("Automatisation"), ActionParameter.TEXT, hint = tr("URI d’intent Android explicite, avec un composant cible"))
        action("apps.setting", tr("Modifier un paramètre système"), tr("Paramètres"), ActionParameter.TEXT, WRITE,
            hint = tr("Paramètre système Android modifiable, sous la forme nom=valeur"))
        action("flash.on", tr("Allumer la lampe torche"), tr("Lampe torche"))
        action("flash.off", tr("Éteindre la lampe torche"), tr("Lampe torche"))
        action("flash.strength", tr("Régler l’intensité de la lampe torche"), tr("Lampe torche"), ActionParameter.NUMBER,
            hint = tr("Intensité en pourcentage (1–100). Nécessite un flash à intensité variable et Android 13+."))
        action("phone.dial", tr("Ouvrir le clavier téléphonique"), tr("Téléphone"), ActionParameter.TEXT, hint = tr("Numéro de téléphone"))
        action("phone.call", tr("Passer un appel"), tr("Téléphone"), ActionParameter.TEXT, PER_PHONE, hint = tr("Numéro de téléphone"))
        action("phone.answer", tr("Répondre à l’appel"), tr("Téléphone"), requirement = PER_PHONE)
        action("phone.end", tr("Raccrocher"), tr("Téléphone"), requirement = PER_PHONE)
        action("phone.sms", tr("Envoyer un SMS"), tr("Téléphone"), ActionParameter.TEXT, tr("Autorisation SMS"), hint = tr("Numéro de téléphone | message"))
        action("phone.compose", tr("Rédiger un SMS"), tr("Téléphone"), ActionParameter.TEXT, hint = tr("Numéro de téléphone | message"))
        action("utility.toast", tr("Afficher un message"), tr("Interface"), ActionParameter.TEXT, hint = tr("Message"))
        action("utility.notify", tr("Créer une notification"), tr("Interface"), ActionParameter.TEXT, hint = tr("Texte de la notification"))
        action("utility.vibrate", tr("Vibrer"), tr("Appareil"), ActionParameter.NUMBER, hint = tr("Durée en millisecondes (1–5000)"))
        action("utility.http", tr("Envoyer une requête HTTP"), tr("Automatisation"), ActionParameter.TEXT, hint = tr("URL pour un GET, ou JSON avec url, method, headers et body. HTTP n’est pas chiffré. La requête part à chaque geste associé."))
        action("vars.set", tr("Définir une variable"), tr("Variables"), ActionParameter.TEXT, hint = tr("nom=valeur. Utilisez {nom} dans un message ou une notification."))
        action("vars.modify", tr("Modifier une variable numérique"), tr("Variables"), ActionParameter.TEXT, hint = tr("nom=quantité à ajouter (peut être négative)"))
        add(KeyMapInterop.action("maps.trigger", tr("Déclencher une association Key Mapper"), MAP))
        for (verb in listOf("pause", "resume", "toggle")) action("maps.$verb", tr("{0} {1}", verbes.getValue(verb).minuscule(), tr("les associations Key Mapper")).majuscule(), MAP, requirement = "Key Mapper")
        for (type in listOf("group","map")) for (verb in listOf("enable","disable","toggle")) {
            action("maps.$type.$verb", tr("{0} {1}", verbes.getValue(verb).minuscule(), if (type == "group") tr("un groupe Key Mapper") else tr("une association Key Mapper")).majuscule(), MAP,
                ActionParameter.TEXT, "Key Mapper", hint = if (type == "group") tr("Collez l’UID du groupe Key Mapper") else tr("Collez l’UID de l’association Key Mapper"))
        }
    } }

    // Retain IDs so an older backup can still restore every supported gesture in the same file.
    val retired by ParLangue { listOf(
        CatalogAction("device.power", tr("Allumer ou éteindre l’écran"), DEVICE),
        CatalogAction("apps.stop", tr("Forcer l’arrêt d’une app"), tr("Apps"), ActionParameter.APP),
        CatalogAction("apps.clear_recent", tr("Fermer une app et la retirer des récentes"), tr("Apps"), ActionParameter.APP),
    ) + listOf("shutdown" to tr("Éteindre l’appareil"), "reboot" to tr("Redémarrer l’appareil")).map { (id, label) ->
        CatalogAction("device.$id", label, DEVICE, ActionParameter.CHOICE, choices = listOf("confirmed" to tr("Confirmé")))
    } }

    private val variableName = Regex("[A-Za-z][A-Za-z0-9_]{0,47}")
    private val phone = Regex("[+0-9 *#().-]{1,48}")
    private fun sms(value: String): Pair<String,String> {
        val number = value.substringBefore('|').trim()
        val message = value.substringAfter('|', "").trim()
        require(phone.matches(number) && number.any(Char::isDigit) && message.isNotBlank()) { tr("Saisissez numéro | message") }
        return number to message
    }
    fun validate(id: String, value: String) {
        when (id) {
            "display.brighter","display.dimmer","flash.strength" -> require(value.toIntOrNull() in 1..100) { tr("Saisissez un pourcentage de 1 à 100") }
            "utility.vibrate" -> require(value.toIntOrNull() in 1..5000) { tr("Saisissez de 1 à 5000 millisecondes") }
            "utility.http" -> httpSpec(value)
            "intent.broadcast","intent.service" -> explicitIntent(value, id)
            "vars.set","vars.modify","apps.setting" -> {
                require('=' in value && variableName.matches(value.substringBefore('='))) { tr("Saisissez nom=valeur") }
                if (id == "vars.modify") require(value.substringAfter('=').toLongOrNull() != null) { tr("Utilisez un nombre entier, positif ou négatif") }
            }
            "phone.sms","phone.compose" -> sms(value)
            "phone.call","phone.dial" -> require(phone.matches(value) && value.any(Char::isDigit)) { tr("Saisissez un numéro de téléphone") }
        }
        if (id.startsWith("maps.map.") || id.startsWith("maps.group.")) KeyMapInterop.uid(value)
    }

    private fun httpSpec(value: String): JSONObject {
        val obj = if (value.startsWith("{")) JSONObject(value) else JSONObject().put("url", value)
        val url = URL(obj.getString("url"))
        require(url.protocol in setOf("https", "http") && url.host.isNotBlank() && url.userInfo == null) { tr("Saisissez une URL HTTP ou HTTPS") }
        val method = obj.optString("method", "GET").uppercase()
        require(method in setOf("GET","HEAD","POST","PUT","PATCH","DELETE")) { tr("Méthode HTTP non prise en charge") }
        require(method !in setOf("GET","HEAD") || !obj.has("body")) { tr("Utilisez une méthode qui accepte un corps de requête") }
        obj.optJSONObject("headers")?.let { headers -> for (name in headers.keys()) {
            require(Regex("[A-Za-z0-9-]+").matches(name) && headers.getString(name).none(Char::isISOControl)) { tr("En-tête HTTP invalide") }
        } }
        return obj
    }

    private fun explicitIntent(encoded: String, id: String): Intent {
        require(encoded.startsWith("intent:") && encoded.endsWith(";end")) { tr("Saisissez un URI d’intent Android") }
        val intent = Intent.parseUri(encoded, Intent.URI_INTENT_SCHEME)
        intent.flags = 0
        intent.selector = null
        intent.clipData = null
        require(intent.component != null || id == "intent.broadcast" && intent.`package` != null) { tr("Choisissez une cible explicite") }
        require(intent.data?.scheme != "file") { tr("Utilisez un URI content") }
        return intent
    }

    suspend fun execute(context: Context, id: String, value: String, launch: (Intent, String) -> String): String {
        val action = requireNotNull(ActionLibrary.find(id))
        if (action.requirement == KeyMapInterop.REQUIREMENT) return KeyMapInterop.trigger(context, value)
        if (id.startsWith("radio.hotspot.")) {
            if (Build.VERSION.SDK_INT >= 36) {
                val result = HotspotControl.apply(context, id.substringAfterLast('.'))
                if (result != null) return result
            }
            return launch(Intent("android.settings.TETHER_SETTINGS"), tr("Confirmez le point d’accès dans les paramètres"))
        }
        if (action.requirement == PANEL) {
            val page = when {
                id.startsWith("radio.wifi.") -> Settings.Panel.ACTION_WIFI
                id.startsWith("radio.bluetooth.") -> Settings.ACTION_BLUETOOTH_SETTINGS
                id.startsWith("radio.airplane.") -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
                id.startsWith("radio.nfc.") -> Settings.ACTION_NFC_SETTINGS
                id.startsWith("display.night.") -> Settings.ACTION_NIGHT_DISPLAY_SETTINGS
                else -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            }
            return launch(Intent(page), tr("Confirmez « ") + action.title + tr(" » dans les paramètres"))
        }
        if (action.requirement == WRITE) return updateSetting(context, id, value)
        if (action.requirement == ACCESS) return global(context, id, action.title)
        if (id.startsWith("maps.")) return KeyMapInterop.control(context, id, value)
        val values = context.getSharedPreferences("action_variables", Context.MODE_PRIVATE)
        fun expand(text: String) = Regex("\\{([A-Za-z][A-Za-z0-9_]*)}").replace(text) { values.getString(it.groupValues[1], "") ?: "" }.take(2048)
        return when (id) {
            "backscreen.pin_crop" ->
                io.github.xiaomibutton.remapper.backscreen.dashboard.FrontCapture.request()
            "backscreen.quick_switch" -> {
                check(MirrorSettings.isEnabled(context)) { tr("Activez d’abord le transfert dans les réglages de l’écran arrière") }
                KeeperService.instance?.quickSwitch?.toggle()
                    ?: KeeperService.start(context, KeeperService.ACTION_QUICK_SWITCH)
                tr("Quick Switch demandé")
            }
            "backscreen.wallpaper.toggle" -> {
                KeeperService.start(context, KeeperService.ACTION_TOGGLE)
                tr("Bascule du fond de l’écran arrière demandée")
            }
            "shade.toggle_quick",
            "shade.toggle_notifications" -> UiActions.toggleShade(id == "shade.toggle_quick")
            "device.secure_lock" -> DeviceAdminLock.apply(context)
            "intent.broadcast" -> {
                context.sendBroadcast(explicitIntent(value, id))
                tr("Broadcast envoyé")
            }
            "intent.service" -> {
                checkNotNull(context.startService(explicitIntent(value,id))) { tr("Service indisponible") }
                tr("Démarrage du service demandé")
            }
            "apps.assistant" -> launch(Intent(Intent.ACTION_ASSIST), action.title)
            "apps.voice" ->
                launch(
                    Intent(android.speech.RecognizerIntent.ACTION_VOICE_SEARCH_HANDS_FREE),
                    action.title)
            "apps.details" ->
                launch(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$value")),
                    action.title)
            "utility.toast" -> {
                Toast.makeText(context, expand(value), Toast.LENGTH_SHORT).show()
                tr("Message affiché")
            }
            "utility.notify" -> {
                val manager = context.getSystemService(NotificationManager::class.java)
                check(manager.areNotificationsEnabled()) { tr("Autorisez les notifications de l’app") }
                manager.notify(692, Notification.Builder(context,"remap_actions").setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentTitle(tr("Bouton IA")).setContentText(expand(value)).setVisibility(Notification.VISIBILITY_PRIVATE).build())
                tr("Notification envoyée")
            }
            "utility.vibrate" -> {
                context.getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(value.toLong(), VibrationEffect.DEFAULT_AMPLITUDE))
                tr("Vibration demandée")
            }
            "utility.http" -> withContext(Dispatchers.IO) {
                val spec = httpSpec(value)
                val connection = URL(spec.getString("url")).openConnection() as HttpURLConnection
                try {
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    connection.instanceFollowRedirects = false
                    connection.useCaches = false
                    connection.requestMethod = spec.optString("method","GET").uppercase()
                    spec.optJSONObject("headers")?.let { h -> for (key in h.keys()) connection.setRequestProperty(key, h.getString(key)) }
                    if (spec.has("body")) {
                        connection.doOutput = true
                        connection.outputStream.use { it.write(spec.getString("body").toByteArray()) }
                    }
                    tr("Réponse HTTP ") + connection.responseCode
                } finally { connection.disconnect() }
            }
            "vars.set","vars.modify" -> {
                val name = value.substringBefore('=')
                val operand = value.substringAfter('=')
                val result = if (id == "vars.set") operand else {
                    val current = values.getString(name,"0")?.toLongOrNull() ?: error(tr("La variable ne contient pas un nombre"))
                    Math.addExact(current, operand.toLong()).toString()
                }
                values.edit().putString(name,result).apply()
                tr("{0} mise à jour", name)
            }
            "phone.dial","phone.call" -> {
                if (id == "phone.call") permission(context, Manifest.permission.CALL_PHONE)
                launch(Intent(if (id == "phone.dial") Intent.ACTION_DIAL else Intent.ACTION_CALL, Uri.fromParts("tel",value,null)), action.title)
            }
            "phone.answer","phone.end" -> {
                if (context.checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) != PackageManager.PERMISSION_GRANTED)
                    error(tr("Accordez l’autorisation Téléphone pour utiliser cette action"))
                @Suppress("DEPRECATION")
                val telecom = context.getSystemService(TelecomManager::class.java)
                @Suppress("DEPRECATION")
                if (id == "phone.answer") telecom.acceptRingingCall() else check(telecom.endCall()) { tr("Android n’a mis fin à aucun appel") }
                tr("Action d’appel demandée")
            }
            "phone.sms","phone.compose" -> {
                val (number, message) = sms(value)
                if (id == "phone.compose") launch(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto",number,null)).putExtra("sms_body",message), "SMS")
                else {
                    permission(context, Manifest.permission.SEND_SMS)
                    val manager = context.getSystemService(SmsManager::class.java)
                    val parts = manager.divideMessage(message)
                    manager.sendMultipartTextMessage(number, null, parts, null, null)
                    tr("SMS transmis à la SIM sélectionnée")
                }
            }
            else -> error(tr("Action d’appareil non gérée : {0}", id))
        }
    }

    private fun permission(context: Context, permission: String) {
        check(context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) { tr("Accordez l’autorisation de l’action dans le sélecteur ou les paramètres de l’app") }
    }

    private suspend fun global(context: Context, id: String, label: String): String {
        val service = ButtonAccessibilityService.connected ?: error(tr("Activez le service d’accessibilité facultatif pour cette action."))
        val key = when (id) {
            "nav.last" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "nav.split" -> AccessibilityService.GLOBAL_ACTION_TOGGLE_SPLIT_SCREEN
            "a11y.shortcut", "a11y.button", "a11y.choose" -> {
                if (Build.VERSION.SDK_INT < 31) error(tr("Nécessite Android 12 ou plus récent"))
                when (id) {
                    "a11y.shortcut" -> AccessibilityService.GLOBAL_ACTION_ACCESSIBILITY_SHORTCUT
                    "a11y.button" -> AccessibilityService.GLOBAL_ACTION_ACCESSIBILITY_BUTTON
                    else -> AccessibilityService.GLOBAL_ACTION_ACCESSIBILITY_BUTTON_CHOOSER
                }
            }
            "device.power_menu" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
            "device.controls" -> return deviceControls(context)
            else -> error(tr("Action de navigation inconnue"))
        }
        check(service.performGlobalAction(key)) { tr("Android ne propose pas « {0} » dans l’état actuel", label) }
        if (id == "nav.last") {
            delay(120)
            check(service.performGlobalAction(key)) { tr("Impossible de changer d’app depuis les récentes") }
        }
        return tr("« {0} » demandé", label)
    }

    private fun deviceControls(context: Context): String {
        val intent = Intent(Intent.ACTION_MAIN).setClassName("com.android.systemui", "com.android.systemui.controls.ui.ControlsActivity")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
        return tr("Commandes des appareils demandées")
    }

    private fun updateSetting(context: Context, id: String, value: String): String {
        check(Settings.System.canWrite(context)) { tr("Autorisez l’app à modifier les paramètres système") }
        val resolver = context.contentResolver
        fun get(key: String) = Settings.System.getInt(resolver, key, 0)
        fun put(key: String, v: Int) = check(Settings.System.putInt(resolver, key, v)) { tr("Android a refusé le réglage") }
        val mode = id.substringAfterLast('.')
        fun flag(key: String) =
            put(
                key,
                when (mode) {
                    "on" -> 1
                    "off" -> 0
                    else -> if (get(key) == 0) 1 else 0
                })
        when {
            id == "apps.setting" -> check(Settings.System.putString(resolver,value.substringBefore('='),value.substringAfter('='))) { tr("Android a refusé le réglage") }
            id.startsWith("display.auto.") -> flag(Settings.System.SCREEN_BRIGHTNESS_MODE)
            id.startsWith("display.rotate.") -> flag(Settings.System.ACCELEROMETER_ROTATION)
            id == "display.brighter" || id == "display.dimmer" -> {
                val amount = (value.toInt() * 255 / 100).coerceAtLeast(1)
                put(Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                put(Settings.System.SCREEN_BRIGHTNESS,(get(Settings.System.SCREEN_BRIGHTNESS) + if (id == "display.brighter") amount else -amount).coerceIn(1,255))
            }
            else -> {
                val orientation = when (id) {
                    "display.portrait" -> 0
                    "display.landscape" -> 1
                    "display.orientation" -> value.toInt()
                    "display.cycle" -> (get(Settings.System.USER_ROTATION) + 1) % 4
                    else -> error(tr("Action d’affichage inconnue"))
                }
                put(Settings.System.ACCELEROMETER_ROTATION,0)
                put(Settings.System.USER_ROTATION,orientation)
            }
        }
        return tr("Réglage mis à jour")
    }
}
