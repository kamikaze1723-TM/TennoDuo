package io.github.xiaomibutton.remapper

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.autonome.AssociationService
import io.github.xiaomibutton.remapper.autonome.Autonome
import io.github.xiaomibutton.remapper.autonome.Etape
import io.github.xiaomibutton.remapper.runtime.RuntimeStatus

/** Réglages → Accès avancé : qui donne à l’app ses accès, Shizuku ou elle-même. */
@Composable
internal fun PageAcces(status: RuntimeStatus, launchSystem: (Intent) -> Unit) {
    val context = LocalContext.current
    QuietText(tr("L’écran arrière et certains boutons demandent plus d’accès qu’une app normale. Shizuku peut les donner, ou TennoDuo tout seul."))
    if (!status.shizukuAuthorized) {
        ShizukuSetup(status, launchSystem)
        if (!Autonome.possible) QuietText(tr("Se passer de Shizuku demande Android 16 ou plus récent."))
        return
    }
    Panel {
        SettingRow(
            tr("Accès actif"),
            if (status.autonome) tr("Donné par TennoDuo, sans Shizuku. À redémarrer après chaque redémarrage du téléphone.")
            else tr("Donné par Shizuku. Pour vous en passer, arrêtez-le dans son app, puis revenez ici."),
            icon = R.drawable.action_lock)
        if (status.autonome) SecondaryButton(tr("Arrêter le service"), { Autonome.arreter(context) },
            Modifier.padding(start = 16.dp, bottom = 14.dp))
    }
}

/** L’activation sans Shizuku, étape par étape. */
@Composable
internal fun CarteAutonome(launchSystem: (Intent) -> Unit) {
    val context = LocalContext.current
    val etat by Autonome.etat.collectAsState()
    val xiaomi = remember { Detection.lire(context).famille == Famille.XIAOMI }
    var suite by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        suite?.invoke()
        suite = null
    }
    // Les notifications servent à taper le code ; le réseau local, à trouver le débogage sans fil (Android 17).
    fun avecPermissions(action: () -> Unit) {
        val manquantes = buildList {
            if (Build.VERSION.SDK_INT >= 33) add("android.permission.POST_NOTIFICATIONS")
            if (Build.VERSION.SDK_INT >= 37) add("android.permission.ACCESS_LOCAL_NETWORK")
        }.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (manquantes.isEmpty()) action() else {
            suite = action
            permissions.launch(manquantes.toTypedArray())
        }
    }
    fun ouvrirOptions() = launchSystem(Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS)
        .putExtra(":settings:fragment_args_key", "toggle_adb_wireless")
        .putExtra(":settings:show_fragment_args", Bundle().apply { putString(":settings:fragment_args_key", "toggle_adb_wireless") }))
    fun associer() = avecPermissions {
        AssociationService.associer(context)
        ouvrirOptions()
    }

    Panel(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        SettingRow(tr("Activer sans Shizuku"), when {
            etat.associe -> tr("TennoDuo est déjà associé. Activez le débogage sans fil, en Wi-Fi, puis touchez « Démarrer ».")
            else -> tr("À faire une seule fois, en deux minutes.")
        }, icon = R.drawable.action_lock)
        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            when (etat.etape) {
                Etape.ASSOCIATION, Etape.DEMARRAGE ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                        QuietText(if (etat.etape == Etape.ASSOCIATION) tr("Vérification du code…") else tr("Démarrage du service…"))
                    }
                Etape.RECHERCHE -> {
                    QuietText(tr("Dans « Débogage sans fil », ouvrez « Associer l’appareil avec un code ». TennoDuo vous demandera le code dans une notification."))
                    Actions {
                        PrimaryButton(tr("Ouvrir les options"), ::ouvrirOptions)
                        TextButton({ AssociationService.annuler(context) }, Modifier.heightIn(min = 48.dp)) { Text(tr("Annuler")) }
                    }
                }
                Etape.CODE -> SaisieCode()
                Etape.REPOS -> {
                    if (!etat.associe) Etapes(xiaomi)
                    Actions {
                        if (etat.associe) {
                            PrimaryButton(tr("Démarrer"), { avecPermissions { AssociationService.demarrer(context) } })
                            SecondaryButton(tr("Ouvrir les options"), ::ouvrirOptions)
                            TextButton(::associer, Modifier.heightIn(min = 48.dp)) { Text(tr("Refaire l’association")) }
                        } else PrimaryButton(tr("Commencer"), ::associer)
                    }
                }
            }
            if (etat.message.isNotEmpty()) Text(etat.message, style = MaterialTheme.typography.bodyMedium,
                color = if (etat.erreur) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun Actions(contenu: @Composable () -> Unit) =
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { contenu() }

@Composable
private fun Etapes(xiaomi: Boolean) {
    val lignes = buildList {
        add(tr("Connectez le téléphone à un Wi-Fi."))
        add(tr("Dans les options pour les développeurs, activez « Débogage USB » et « Débogage sans fil ». Options absentes ? Touchez sept fois la version du système dans « À propos du téléphone »."))
        if (xiaomi) add(tr("Activez aussi « Débogage USB (paramètres de sécurité) » : sans lui, HyperOS bloque les actions."))
        add(tr("Touchez « Commencer », puis « Débogage sans fil » et « Associer l’appareil avec un code »."))
        add(tr("Laissez cette fenêtre ouverte et tapez le code dans la notification de TennoDuo."))
    }
    lignes.forEachIndexed { i, texte -> QuietText("${i + 1}. $texte") }
    if (xiaomi) QuietText(tr("Pas de champ dans la notification ? Choisissez le style de notification « Android » dans les réglages, ou ouvrez TennoDuo en fenêtre flottante pour y taper le code."))
}

@Composable
private fun SaisieCode() {
    val context = LocalContext.current
    var code by remember { mutableStateOf("") }
    QuietText(tr("Entrez le code à 6 chiffres affiché par Android"))
    EditorField(code, { code = it.filter(Char::isDigit).take(6) }, Modifier.fillMaxWidth(), { Text(tr("Code à 6 chiffres")) },
        singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
    Actions {
        PrimaryButton(tr("Associer"), { AssociationService.code(context, code) }, enabled = code.length == 6)
        TextButton({ AssociationService.annuler(context) }, Modifier.heightIn(min = 48.dp)) { Text(tr("Annuler")) }
    }
}
