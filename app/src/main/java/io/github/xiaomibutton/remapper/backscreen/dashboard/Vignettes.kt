package io.github.xiaomibutton.remapper.backscreen.dashboard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.R
import io.github.xiaomibutton.remapper.TileShape
import io.github.xiaomibutton.remapper.fr
import org.json.JSONObject

/** Des vignettes en lignes égales, sans défilement propre : la page défile déjà. */
@Composable
internal fun <T> Grille(items: List<T>, colonnes: Int, contenu: @Composable (T) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items.chunked(colonnes).forEach { ligne ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ligne.forEach { Box(Modifier.weight(1f)) { contenu(it) } }
                repeat(colonnes - ligne.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun Vignette(
    titre: String,
    choisie: Boolean,
    clic: () -> Unit,
    dessin: @Composable BoxScope.() -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxWidth().clip(TileShape).selectable(choisie, role = Role.RadioButton, onClick = clic),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(
                Modifier.fillMaxWidth()
                    .aspectRatio(1.5f)
                    .clip(TileShape)
                    .background(c.surfaceContainerHighest)
                    .then(if (choisie) Modifier.border(3.dp, c.primary, TileShape) else Modifier),
                contentAlignment = Alignment.Center,
                content = dessin)
            Text(
                titre,
                Modifier.padding(horizontal = 4.dp),
                style = MaterialTheme.typography.labelMedium,
                color = if (choisie) c.primary else c.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
}

@Composable
internal fun ChoixFond(s: DashboardStore) {
    val c = MaterialTheme.colorScheme
    val actuel = s.value("scene", DashboardStore.WALLPAPER)
    val fonds =
        listOf(DashboardStore.WALLPAPER, "Photo", "Video", SCENE_HTML, DEGRADE) +
            FONDS_ANIMES +
            listOf("Solid color", "Silk", "Clay waves", "Soft metal", "Warm", "Dark")
    Grille(fonds, 3) { fond ->
        Vignette(
            fr(fond), fond == actuel,
            {
                s.set("scene", fond)
                if (fond != "Photo" && fond != "Video") applyToWallpaper(s.context, true)
            }) {
                val icone =
                    when (fond) {
                        DashboardStore.WALLPAPER -> R.drawable.action_view_carousel
                        "Photo" -> R.drawable.rear_ic_image
                        "Video" -> R.drawable.action_play_arrow
                        SCENE_HTML -> R.drawable.action_code
                        else -> null
                    }
                val teinte = ink(s, "Live wallpaper color", c.primary)
                when {
                    icone != null -> Icon(painterResource(icone), null, Modifier.size(26.dp), tint = c.primary)
                    fond == DEGRADE -> FondDegrade(s, 0f, Modifier.fillMaxSize())
                    fond in FONDS_ANIMES && android.os.Build.VERSION.SDK_INT >= 33 -> FondAnime(s, fond, .3f, 0f, Modifier.fillMaxSize())
                    else ->
                        Box(
                            Modifier.fillMaxSize()
                                .background(
                                    when (fond) {
                                        "Solid color" -> SolidColor(ink(s, "Background", c.surface))
                                        "Silk" -> Brush.linearGradient(listOf(c.surface, teinte, c.surface))
                                        "Clay waves" -> Brush.verticalGradient(listOf(c.surface, teinte.copy(alpha = .5f), teinte))
                                        "Soft metal" -> Brush.horizontalGradient(listOf(teinte, c.surface, teinte.copy(alpha = .6f)))
                                        "Warm" -> Brush.radialGradient(listOf(c.primaryContainer, c.surface))
                                        else -> SolidColor(Color(0xFF07090D))
                                    }))
                }
            }
    }
}

@Composable
internal fun ChoixCadran(s: DashboardStore) {
    val actuel = s.value("clockFace", "Digital")
    // Une heure fixe : toutes les vignettes se comparent, sans se redessiner chaque seconde.
    val heure = remember { System.currentTimeMillis() }
    Grille(CADRANS, 3) { cadran ->
        Vignette(fr(cadran), cadran == actuel, { s.set("clockFace", cadran) }) {
            Box(Modifier.fillMaxSize().background(Color(0xFF0B0F16)).padding(4.dp), contentAlignment = Alignment.Center) {
                ClockFace(s, heure, false, Color(0xFFE8EEF7), vignette = cadran)
            }
        }
    }
}

@Composable
internal fun VignetteTheme(titre: String, theme: JSONObject, appliquer: () -> Unit) {
    fun couleur(cle: String) = theme.optString("hex.$cle").takeIf { it.isNotEmpty() }?.let { couleurDe(it) }
    val fonds = listOf("Fond 1", "Fond 2", "Fond 3").mapNotNull(::couleur)
    val uni = couleur("Background") ?: Color(0xFF0B0F16)
    Vignette(fr(titre), false, appliquer) {
        Box(
            Modifier.fillMaxSize()
                .background(if (fonds.size > 1) Brush.linearGradient(fonds) else SolidColor(uni)),
            contentAlignment = Alignment.Center) {
                Text(
                    "17:42",
                    style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Light),
                    color = couleur("Clock") ?: Color.White)
            }
    }
}
