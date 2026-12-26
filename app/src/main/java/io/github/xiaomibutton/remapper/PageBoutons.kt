package io.github.xiaomibutton.remapper

import android.content.Intent
import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.runtime.ButtonAccessibilityService
import io.github.xiaomibutton.remapper.runtime.ReglagesTouches
import io.github.xiaomibutton.remapper.runtime.RemapperRuntime
import io.github.xiaomibutton.remapper.runtime.RuntimeStatus
import io.github.xiaomibutton.remapper.runtime.ToucheLaterale

internal const val BOUTON_IA = "IA"

/** Les réglages des boutons latéraux, relus à chaque changement. */
@Composable
internal fun reglagesTouches(): Pair<ReglagesTouches, Int> {
    val context = LocalContext.current
    val reglages = remember(context) { ReglagesTouches(context) }
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(reglages) {
        val ecoute = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> version++ }
        reglages.prefs.registerOnSharedPreferenceChangeListener(ecoute)
        onDispose { reglages.prefs.unregisterOnSharedPreferenceChangeListener(ecoute) }
    }
    return reglages to version
}

@Composable
internal fun LigneGeste(
    geste: GestureSlot,
    description: String,
    action: ActionSpec,
    icones: PickerIconCache,
    actif: Boolean = true,
    modifier: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth()
            .clickable(enabled = actif, role = Role.Button, onClickLabel = tr("Choisir l’action"), onClick = modifier)
            .heightIn(min = 66.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        LineIcon(geste.mark, Modifier.size(32.dp), if (actif) c.primary else c.onSurfaceVariant)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(geste.title, style = MaterialTheme.typography.titleSmall, color = if (actif) c.onSurface else c.onSurfaceVariant)
            QuietText(description)
        }
        if (action.kind != ActionKind.NONE) MappedActionIcon(action, icones)
        else
            Box(
                Modifier.size(40.dp).clip(TileShape).background(c.surfaceContainerHigh),
                contentAlignment = Alignment.Center) {
                    LineIcon(Mark.PLUS, Modifier.size(18.dp), c.onSurfaceVariant)
                }
    }
}

@Composable
internal fun PageBoutons(
    config: AppConfig,
    status: RuntimeStatus,
    avecIa: Boolean,
    choisi: String,
    choisir: (String) -> Unit,
    ouvrirDelais: () -> Unit,
    contenuIa: @Composable () -> Unit,
    launchSystem: (Intent) -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val (reglages, version) = reglagesTouches()
    Headline(tr("Boutons"))
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        @Composable
        fun onglet(cle: String, nom: String, icone: Int?, actif: Boolean) {
            val pris = cle == choisi
            Column(
                Modifier.weight(1f)
                    .clip(PanelShape)
                    .background(if (pris) c.primaryContainer else c.surfaceContainer)
                    .selectable(pris, role = Role.Tab) { choisir(cle) }
                    .padding(horizontal = 3.dp, vertical = 13.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                val encre = if (pris) c.onPrimaryContainer else c.onSurfaceVariant
                if (icone == null) LineIcon(Mark.BUTTON, Modifier.size(23.dp), encre)
                else Icon(painterResource(icone), null, Modifier.size(23.dp), tint = encre)
                Text(nom, style = MaterialTheme.typography.labelMedium, color = encre, textAlign = TextAlign.Center, maxLines = 1)
                Box(
                    Modifier.size(width = 18.dp, height = 3.dp)
                        .clip(TileShape)
                        .background(if (actif) c.primary else c.outlineVariant))
            }
        }
        if (avecIa) onglet(BOUTON_IA, tr("IA"), null, status.running)
        remember(version) { ToucheLaterale.entries.map { it to reglages.utile(it) } }.forEach { (t, actif) ->
            onglet(
                t.name,
                t.titre,
                when (t) {
                    ToucheLaterale.VOLUME_HAUT -> R.drawable.action_volume_up
                    ToucheLaterale.VOLUME_BAS -> R.drawable.action_volume_down
                    ToucheLaterale.ALIMENTATION -> R.drawable.action_power_settings_new
                },
                actif)
        }
    }
    val touche = ToucheLaterale.entries.find { it.name == choisi }
    if (touche == null) {
        contenuIa()
        Panel {
            SettingRow(tr("Délais, conditions et profils par app"), onClick = ouvrirDelais, icon = R.drawable.action_tune)
        }
    } else key(touche) { BoutonLateral(touche, reglages, version, status, launchSystem) }
    if (status.lastAction.isNotBlank()) QuietText(tr("Dernière action : {0}", status.lastAction), Modifier.padding(horizontal = 4.dp))
}

@Composable
internal fun ActiverAccessibilite(ancien: Boolean) {
    val context = LocalContext.current
    Panel(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        SettingRow(
            if (ancien) tr("Réactivez le service d’accessibilité") else tr("Activez le service d’accessibilité"),
            if (ancien) tr("Il a été activé avant cette version. Désactivez-le, puis activez-le à nouveau pour qu’il reçoive les boutons de volume.")
            else tr("Cherchez « TennoDuo ». S’il est grisé : Infos sur l’appli → ⋮ → Autoriser les paramètres restreints."),
            icon = R.drawable.action_accessibility_new)
        PrimaryButton(
            tr("Ouvrir l’accessibilité"),
            { RemapperRuntime.openAccessibility(context) },
            Modifier.padding(start = 16.dp, bottom = 14.dp))
    }
}

/** Le raccourci d’origine qui se lancerait en même temps que l’action choisie. */
internal fun conflitAllumage(famille: Famille): String =
    when (famille) {
        Famille.SAMSUNG -> tr("Sur un Samsung, le double appui ouvre déjà l’appareil photo : changez-le dans Paramètres → Fonctions avancées → Bouton latéral.")
        Famille.PIXEL -> tr("Sur un Pixel, le double appui ouvre déjà l’appareil photo : désactivez-le dans Paramètres → Système → Gestes.")
        else -> tr("Si votre téléphone lance déjà quelque chose au double appui, désactivez-le dans ses paramètres.")
    }

@Composable
private fun BoutonLateral(
    t: ToucheLaterale,
    r: ReglagesTouches,
    /** Change à chaque réglage enregistré, pour relire les valeurs sans recréer la page. */
    version: Int,
    status: RuntimeStatus,
    launchSystem: (Intent) -> Unit,
) {
    val context = LocalContext.current
    val icones = remember { PickerIconCache() }
    val volume = t != ToucheLaterale.ALIMENTATION
    val actif = remember(version) { r.active(t) }
    Panel {
        SettingRow(
            tr("Personnaliser {0}", if (volume) t.titre else tr("l’allumage")),
            when {
                !actif -> tr("Comportement normal d’Android")
                !r.utile(t) -> tr("Choisissez une action pour un geste")
                !status.accessibilityConnected -> tr("En attente du service d’accessibilité")
                !volume && !status.shizukuAuthorized -> tr("En attente de Shizuku")
                else -> tr("Actif")
            },
            { r.activer(t, !actif) },
            checked = actif,
            trailing = { Switch(actif, onCheckedChange = null) })
    }
    val ancien = status.accessibilityConnected && volume && ButtonAccessibilityService.connected?.filtreTouches == false
    if (actif && (!status.accessibilityConnected || ancien))
        ActiverAccessibilite(ancien)
    if (actif && !volume && !status.shizukuAuthorized) ShizukuSetup(status, launchSystem)
    var edition by rememberSaveable { mutableStateOf<GestureSlot?>(null) }
    GroupTitle(tr("Gestes"))
    Panel {
        t.gestes.forEachIndexed { i, g ->
            if (i > 0) RowDivider(start = 60)
            val a = r.action(t, g)
            val texte =
                when {
                    a.kind != ActionKind.NONE -> actionLabel(a, context)
                    volume && g == GestureSlot.SINGLE -> if (t == ToucheLaterale.VOLUME_HAUT) tr("Monte le volume") else tr("Baisse le volume")
                    volume && g == GestureSlot.LONG -> tr("Règle le volume en continu")
                    else -> tr("Aucune action")
                }
            LigneGeste(g, texte, a, icones) { edition = g }
        }
    }
    edition?.let { g ->
        ActionPicker(g, r.action(t, g), { edition = null }) { a ->
            r.regler(t, g, a)
            // Choisir une action suffit : pas besoin de penser à l’interrupteur ensuite.
            if (a.kind != ActionKind.NONE) r.activer(t, true)
            edition = null
        }
    }
    GroupTitle(tr("Options"))
    Panel {
        @Composable
        fun option(cle: String, defaut: Boolean, titre: String, detail: String, icone: Int) {
            val oui = r.option(cle, defaut)
            SettingRow(
                titre, detail, { r.reglerOption(cle, !oui) }, checked = oui, icon = icone,
                trailing = { Switch(oui, onCheckedChange = null) })
            RowDivider(start = 68)
        }
        if (volume) {
            option(
                ReglagesTouches.VOLUME_IMMEDIAT, true, tr("Volume sans attente"),
                tr("Le volume change dès l’appui, puis revient si un geste est reconnu"), R.drawable.action_volume_up)
            option(
                ReglagesTouches.DEVERROUILLE, false, tr("Seulement déverrouillé"),
                tr("Garde le volume normal sur l’écran de verrouillage"), R.drawable.action_lock)
        } else
            option(
                ReglagesTouches.RALLUMER, true, tr("Rallumer l’écran"), tr("Rallume l’écran avant l’action si les appuis l’ont éteint"),
                R.drawable.action_brightness_high)
        option(ReglagesTouches.VIBRER, true, tr("Vibrer"), tr("Confirme qu’un geste a été reconnu"), R.drawable.action_vibration)
        TimingControl(
            tr("Intervalle entre appuis"), tr("Écart maximal entre deux appuis d’un même geste."), r.intervalle, 150..800, 10) {
                r.intervalle = it
            }
        if (volume) {
            RowDivider()
            TimingControl(tr("Appui long"), tr("Durée de maintien avant l’appui long."), r.maintien, 300..1800, 25) { r.maintien = it }
        }
    }
    QuietText(
        if (volume)
            tr("Fonctionne quand l’écran est allumé. Pendant un appel ou une sonnerie, les boutons gardent leur rôle normal. Des appuis rapprochés pour changer vite le volume comptent comme un double ou un triple appui si vous leur avez donné une action.")
        else if (Detection.lire(context).famille != Famille.XIAOMI)
            tr("Android garde toujours l’action normale du bouton : l’écran s’allume ou s’éteint à chaque appui, et l’appui long ouvre le menu ou l’assistant. {0} Cinq appuis rapides peuvent déclencher l’appel d’urgence.", conflitAllumage(Detection.lire(context).famille))
        else
            tr("Android garde toujours l’action normale du bouton : l’écran s’allume ou s’éteint à chaque appui, et l’appui long ouvre le menu ou l’assistant. Si HyperOS lance déjà quelque chose au double appui, désactivez-le dans ses raccourcis de gestes. Cinq appuis rapides peuvent déclencher l’appel d’urgence."),
        Modifier.padding(horizontal = 4.dp))
}
