package io.github.xiaomibutton.remapper

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.backscreen.core.KeeperService
import io.github.xiaomibutton.remapper.backscreen.core.isRearScreenPlatform
import io.github.xiaomibutton.remapper.backscreen.dashboard.DashboardPreview
import io.github.xiaomibutton.remapper.backscreen.dashboard.DashboardStore
import io.github.xiaomibutton.remapper.backscreen.dashboard.OngletArriere
import io.github.xiaomibutton.remapper.backscreen.wallpaper.WallpaperSettings
import io.github.xiaomibutton.remapper.runtime.RuntimeStatus
import io.github.xiaomibutton.remapper.runtime.ToucheLaterale
import kotlinx.coroutines.delay

/** Ce qui compte au premier coup d’œil : l’écran arrière, ce qui est actif, et les raccourcis utiles. */
@Composable
internal fun PageAccueil(
    config: AppConfig,
    status: RuntimeStatus,
    tel: Telephone,
    ouvrirArriere: (OngletArriere) -> Unit,
    ouvrirBouton: (String) -> Unit,
    ouvrirTelephone: () -> Unit,
    launchSystem: (Intent) -> Unit,
) {
    val context = LocalContext.current
    val c = MaterialTheme.colorScheme
    val pret = status.shizukuAuthorized
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Headline(tr("Accueil"))
            QuietText(tel.nom)
        }
        // Sans écran arrière ni bouton IA, l’app marche avec l’accessibilité : Shizuku ne sert qu’à l’allumage.
        val vert = if (tel.boutonsSeuls) status.accessibilityConnected else pret
        Text(
            when {
                tel.boutonsSeuls -> if (vert) tr("Prêt") else tr("Accessibilité à activer")
                vert -> if (status.autonome) tr("Accès prêt") else tr("Shizuku prêt")
                else -> tr("Accès à configurer")
            },
            Modifier.clip(CircleShape)
                .background(if (vert) c.primaryContainer else c.errorContainer)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelMedium,
            color = if (vert) c.onPrimaryContainer else c.onErrorContainer)
    }
    if (tel.boutonsSeuls) {
        if (!status.accessibilityConnected) ActiverAccessibilite(ancien = false)
    } else if (!pret) ShizukuSetup(status, launchSystem)
    if (tel.ecranArriere && isRearScreenPlatform()) {
        val s = remember(context) { DashboardStore(context) }
        val affiche by
            produceState(WallpaperSettings.isEnabled(context)) {
                while (true) {
                    value = WallpaperSettings.isEnabled(context)
                    delay(500)
                }
            }
        DashboardPreview(
            s, null, ambient = false, shortcuts = false, chooseWallpaper = { ouvrirArriere(OngletArriere.FOND) },
            modifier = Modifier.fillMaxWidth())
        Panel {
            SettingRow(
                tr("Fond personnalisé"),
                if (affiche) fr(s.value("scene", DashboardStore.WALLPAPER)) else tr("L’écran arrière de Xiaomi est affiché"),
                { if (pret) KeeperService.setWallpaper(context, !affiche) },
                checked = affiche,
                enabled = pret,
                trailing = { Switch(affiche, onCheckedChange = null, enabled = pret) })
        }
        val tuiles =
            listOf(
                Triple(OngletArriere.FOND, tr("Changer le fond"), R.drawable.rear_ic_image),
                Triple(OngletArriere.THEMES, tr("Thèmes"), R.drawable.action_apps),
                Triple(OngletArriere.HORLOGE, tr("Horloge"), R.drawable.action_alarm),
                Triple(OngletArriere.ELEMENTS, tr("Éléments"), R.drawable.action_touch_app),
            )
        tuiles.chunked(2).forEach { ligne ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ligne.forEach { (onglet, nom, icone) ->
                    Surface(
                        onClick = { ouvrirArriere(onglet) },
                        modifier = Modifier.weight(1f),
                        shape = PanelShape,
                        color = c.surfaceContainer,
                        border = contourBloc(),
                    ) {
                        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(
                                Modifier.size(38.dp).clip(TileShape).background(c.primaryContainer),
                                contentAlignment = Alignment.Center) {
                                    Icon(painterResource(icone), null, Modifier.size(20.dp), tint = c.onPrimaryContainer)
                                }
                            Text(nom, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
        }
    }
    GroupTitle(tr("Boutons"))
    val (touches, version) = reglagesTouches()
    Panel {
        @Composable
        fun ligne(nom: String, detail: String, icone: Int?, clic: () -> Unit) =
            SettingRow(nom, detail, clic, mark = if (icone == null) Mark.BUTTON else null, icon = icone)
        if (tel.boutonIa) {
            ligne(tr("Bouton IA"), if (status.running) actionLabel(config.single, context) else tr("Comportement de Xiaomi"), null) {
                ouvrirBouton(BOUTON_IA)
            }
            RowDivider(start = 68)
        }
        key(version) {
            ToucheLaterale.entries.forEachIndexed { i, t ->
                if (i > 0) RowDivider(start = 68)
                val nombre = if (touches.active(t)) t.gestes.count { touches.attribue(t, it) } else 0
                ligne(
                    t.titre,
                    when (nombre) {
                        0 -> tr("Comportement normal")
                        1 -> tr("1 geste personnalisé")
                        else -> tr("{0} gestes personnalisés", nombre)
                    },
                    when (t) {
                        ToucheLaterale.VOLUME_HAUT -> R.drawable.action_volume_up
                        ToucheLaterale.VOLUME_BAS -> R.drawable.action_volume_down
                        ToucheLaterale.ALIMENTATION -> R.drawable.action_power_settings_new
                    }) {
                        ouvrirBouton(t.name)
                    }
            }
        }
    }
    Panel {
        SettingRow(tr("Mon téléphone"), resumeTelephone(tel), ouvrirTelephone, icon = R.drawable.action_smartphone)
    }
}
