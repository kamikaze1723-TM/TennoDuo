package io.github.xiaomibutton.remapper

import android.content.Intent
import android.provider.Settings
import io.github.xiaomibutton.remapper.runtime.PermittedCommands
import java.net.URI

internal val systemPages by ParLangue { linkedMapOf(
    Settings.ACTION_SETTINGS to tr("Accueil des paramètres"), Settings.ACTION_WIFI_SETTINGS to "Wi-Fi",
    Settings.ACTION_BLUETOOTH_SETTINGS to "Bluetooth", Settings.ACTION_DISPLAY_SETTINGS to tr("Affichage"),
    Settings.ACTION_SOUND_SETTINGS to tr("Son et vibration"), Settings.ACTION_ACCESSIBILITY_SETTINGS to tr("Accessibilité"),
    Settings.ACTION_APPLICATION_SETTINGS to tr("Applications"), Settings.ACTION_LOCATION_SOURCE_SETTINGS to tr("Localisation"),
    Settings.ACTION_NFC_SETTINGS to "NFC", Settings.ACTION_SECURITY_SETTINGS to tr("Sécurité"),
    Settings.ACTION_BATTERY_SAVER_SETTINGS to tr("Économie de batterie"), Settings.ACTION_INTERNAL_STORAGE_SETTINGS to tr("Stockage"),
    Settings.ACTION_WIRELESS_SETTINGS to tr("Connexions sans fil"),
    Settings.ACTION_AIRPLANE_MODE_SETTINGS to tr("Mode avion"),
    Settings.ACTION_DATA_ROAMING_SETTINGS to tr("Réseaux mobiles"),
    Settings.ACTION_DATA_USAGE_SETTINGS to tr("Consommation des données"),
    Settings.ACTION_NIGHT_DISPLAY_SETTINGS to tr("Éclairage nocturne"),
    Settings.ACTION_CAPTIONING_SETTINGS to tr("Sous-titres"),
    Settings.ACTION_CAST_SETTINGS to tr("Diffusion"),
    Settings.ACTION_DEVICE_INFO_SETTINGS to tr("À propos du téléphone"),
    Settings.ACTION_DATE_SETTINGS to tr("Date et heure"),
    Settings.ACTION_INPUT_METHOD_SETTINGS to tr("Claviers"),
    Settings.ACTION_HARD_KEYBOARD_SETTINGS to tr("Clavier physique"),
    Settings.ACTION_LOCALE_SETTINGS to tr("Langues"),
    Settings.ACTION_MEMORY_CARD_SETTINGS to tr("Carte mémoire"),
    Settings.ACTION_PRINT_SETTINGS to tr("Impression"),
    Settings.ACTION_PRIVACY_SETTINGS to tr("Confidentialité"),
    Settings.ACTION_SEARCH_SETTINGS to tr("Rechercher"),
    Settings.ACTION_SYNC_SETTINGS to tr("Comptes et synchronisation"),
    "android.settings.USER_SETTINGS" to tr("Utilisateurs"),
    Settings.ACTION_VPN_SETTINGS to "VPN",
    Settings.ACTION_HOME_SETTINGS to tr("Écran d’accueil par défaut"),
    Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS to tr("Apps par défaut"),
    Settings.ACTION_MANAGE_OVERLAY_PERMISSION to tr("Superposition aux autres apps"),
    Settings.ACTION_MANAGE_WRITE_SETTINGS to tr("Modifier les paramètres système"),
    Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS to tr("Accès aux notifications"),
    Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS to tr("Accès Ne pas déranger"),
    Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS to tr("Optimisation de la batterie"),
    Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS to tr("Options pour les développeurs"),
    Settings.ACTION_FINGERPRINT_ENROLL to tr("Ajout d’une empreinte"),
    Settings.ACTION_USAGE_ACCESS_SETTINGS to tr("Accès aux données d’utilisation"),
    Settings.Panel.ACTION_INTERNET_CONNECTIVITY to tr("Panneau Internet"),
    Settings.Panel.ACTION_VOLUME to tr("Panneau du volume"),
    Settings.Panel.ACTION_WIFI to tr("Panneau Wi-Fi"),
    Settings.Panel.ACTION_NFC to tr("Panneau NFC")
) }

private val packagePattern = Regex("[A-Za-z][A-Za-z0-9_]*(?:\\.[A-Za-z][A-Za-z0-9_]*)*")

internal fun validatePackage(value: String) {
    require(value.length <= 255 && value.matches(packagePattern)) { tr("Nom de paquet d’application invalide") }
}

private fun validateIntentUri(value: String) {
    require(value.startsWith("intent:") && value.contains("#Intent;") && value.endsWith(";end")) {
        tr("Saisissez un URI d’intent Android, avec sa section #Intent; et ;end")
    }
    // Normal parse flags strip URI-grant flags. Intent text is launched only as the app user.
    val intent = Intent.parseUri(value, Intent.URI_INTENT_SCHEME)
    require(!intent.data?.scheme.equals("file", true) &&
        !intent.selector?.data?.scheme.equals("file", true)) { tr("Utilisez un URI content au lieu d’un URI file") }
}

internal fun validateAction(action: ActionSpec) {
    val limit = if (action.kind == ActionKind.SEQUENCE) SequenceConfig.MAX_LENGTH else 2048
    require(action.value.length <= limit && action.extra.length <= 2048) { tr("L’action est trop longue") }
    require(action.value.none { it.isISOControl() } && action.extra.none { it.isISOControl() }) {
        tr("L’action contient un caractère de contrôle")
    }
    require(action.kind in setOf(ActionKind.SHORTCUT, ActionKind.CATALOG) || action.extra.isEmpty()) { tr("Données d’action supplémentaires inattendues") }
    require(action.label.length <= 120 && action.label.none { it.isISOControl() } &&
        (action.kind in setOf(ActionKind.SHORTCUT, ActionKind.CATALOG, ActionKind.QUICK_TILE) || action.label.isEmpty())) { tr("Libellé d’action invalide") }
    when (action.kind) {
        ActionKind.URL -> {
            val uri = URI(action.value)
            require(uri.scheme in listOf("https", "http") && !uri.host.isNullOrBlank()) {
                tr("Saisissez une adresse web complète commençant par https:// ou http://")
            }
        }
        ActionKind.INTENT -> validateIntentUri(action.value)
        ActionKind.SHORTCUT -> if (action.extra.isEmpty()) {
            validateIntentUri(action.value)
        } else {
            validatePackage(action.value)
            require(action.extra.isNotBlank()) { tr("L’identifiant du raccourci est vide") }
        }
        ActionKind.QUICK_TILE -> QuickSettingsTiles.parse(action.value)
        ActionKind.SETTINGS -> require(action.value in systemPages) { tr("Page de paramètres inconnue") }
        ActionKind.SHELL -> require(PermittedCommands.accepts(action.value)) { tr("Commande absente de la liste autorisée") }
        ActionKind.SEQUENCE -> SequenceConfig.fromAction(action)
        ActionKind.CATALOG -> ActionLibrary.validate(action.value, action.extra)
        ActionKind.APP -> validatePackage(action.value)
        else -> require(action.value.isEmpty()) { tr("Cette action n’accepte pas de valeur") }
    }
}

