package io.github.xiaomibutton.remapper

import android.content.Context
import android.content.res.Configuration
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/** L’apparence de l’app elle-même : couleur, clair ou sombre, arrondis et taille du texte. */
internal object Apparence {
    const val AUTO = "Automatique"
    const val CLAIR = "Clair"
    const val SOMBRE = "Sombre"
    const val ARRONDI = 22

    /** 0 garde le bleu d’origine. */
    var accent by mutableIntStateOf(0)
        private set

    var mode by mutableStateOf(AUTO)
        private set

    var noir by mutableStateOf(false)
        private set

    var arrondi by mutableIntStateOf(ARRONDI)
        private set

    var texte by mutableFloatStateOf(1f)
        private set

    /** Un trait autour des blocs. */
    var contour by mutableStateOf(false)
        private set

    /** La barre du bas sans texte. */
    var icones by mutableStateOf(false)
        private set

    private fun prefs(c: Context) = c.applicationContext.getSharedPreferences("apparence", Context.MODE_PRIVATE)

    fun charger(c: Context) {
        val p = prefs(c)
        accent = p.getInt("accent", 0)
        mode = p.getString("mode", AUTO) ?: AUTO
        noir = p.getBoolean("noir", false)
        arrondi = p.getInt("arrondi", ARRONDI).coerceIn(0, 40)
        texte = p.getFloat("texte", 1f).coerceIn(.8f, 1.4f)
        contour = p.getBoolean("contour", false)
        icones = p.getBoolean("icones", false)
        // Les écrans en XML (galerie, notifications, batterie…) suivent le même choix.
        AppCompatDelegate.setDefaultNightMode(
            when (mode) {
                CLAIR -> AppCompatDelegate.MODE_NIGHT_NO
                SOMBRE -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            },
        )
    }

    fun regler(
        c: Context,
        accent: Int = this.accent,
        mode: String = this.mode,
        noir: Boolean = this.noir,
        arrondi: Int = this.arrondi,
        texte: Float = this.texte,
        contour: Boolean = this.contour,
        icones: Boolean = this.icones,
    ) {
        prefs(c)
            .edit()
            .putInt("accent", accent)
            .putString("mode", mode)
            .putBoolean("noir", noir)
            .putInt("arrondi", arrondi)
            .putFloat("texte", texte)
            .putBoolean("contour", contour)
            .putBoolean("icones", icones)
            .apply()
        charger(c)
    }

    fun reinitialiser(c: Context) {
        prefs(c).edit().clear().apply()
        charger(c)
    }
}

@Composable
internal fun modeSombre(): Boolean =
    when (Apparence.mode) {
        Apparence.CLAIR -> false
        Apparence.SOMBRE -> true
        else -> isSystemInDarkTheme()
    }

/** Un contexte dont les couleurs sont celles du mode choisi, même si le système est dans l’autre. */
internal fun contexteCouleurs(c: Context, configuration: Configuration, sombre: Boolean): Context =
    c.createConfigurationContext(
        Configuration(configuration).apply {
            uiMode =
                (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                    if (sombre) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO
        },
    )

internal fun ColorScheme.personnaliser(accent: Int, sombre: Boolean, noir: Boolean): ColorScheme {
    var r = this
    if (accent != 0) {
        val a = Color(accent)
        // Assez clair sur fond sombre, assez foncé sur fond clair, pour rester lisible.
        var p = a
        var n = 0
        while (n++ < 12 && if (sombre) p.luminance() < .3f else p.luminance() > .24f)
            p = lerp(p, if (sombre) Color.White else Color.Black, .14f)
        fun neutre(c: Color): Color {
            val g = (c.red + c.green + c.blue) / 3f
            return lerp(Color(g, g, g), a, if (sombre) .05f else .025f)
        }
        val fond = neutre(surface)
        r =
            copy(
                primary = p,
                onPrimary = if (p.luminance() > .36f) Color.Black else Color.White,
                primaryContainer = lerp(fond, a, if (sombre) .34f else .2f),
                onPrimaryContainer = lerp(a, if (sombre) Color.White else Color.Black, if (sombre) .72f else .58f),
                secondary = lerp(p, onSurfaceVariant, .5f),
                onSecondary = if (sombre) Color.Black else Color.White,
                secondaryContainer = lerp(fond, a, if (sombre) .22f else .13f),
                onSecondaryContainer = lerp(a, if (sombre) Color.White else Color.Black, if (sombre) .8f else .68f),
                tertiary = p,
                surface = fond,
                surfaceTint = p,
                background = neutre(background),
                surfaceContainerLowest = neutre(surfaceContainerLowest),
                surfaceContainerLow = neutre(surfaceContainerLow),
                surfaceContainer = neutre(surfaceContainer),
                surfaceContainerHigh = neutre(surfaceContainerHigh),
                surfaceContainerHighest = neutre(surfaceContainerHighest),
                surfaceVariant = neutre(surfaceVariant),
                onBackground = neutre(onBackground),
                onSurface = neutre(onSurface),
                onSurfaceVariant = neutre(onSurfaceVariant),
                outline = neutre(outline),
                outlineVariant = neutre(outlineVariant),
                inverseSurface = neutre(inverseSurface),
                inverseOnSurface = neutre(inverseOnSurface),
            )
    }
    if (noir && sombre)
        r =
            r.copy(
                background = Color.Black,
                surface = Color.Black,
                surfaceContainerLowest = Color.Black,
                surfaceContainerLow = lerp(Color.Black, r.surfaceContainerLow, .5f),
                surfaceContainer = lerp(Color.Black, r.surfaceContainer, .5f),
                surfaceContainerHigh = lerp(Color.Black, r.surfaceContainerHigh, .65f),
            )
    return r
}

internal val nuancier =
    listOf(
        0xFFE5484D, 0xFFC8553A, 0xFFFF7A45, 0xFFFFB454, 0xFFFFE066, 0xFF9BD84A, 0xFF30C48D, 0xFF22D3EE, 0xFF3B9EFF,
        0xFF5B6CFF, 0xFF9B5CFF, 0xFFE255E0, 0xFFFF5C9A, 0xFFFFFFFF, 0xFFB8C0CC, 0xFF5D6673, 0xFF000000,
    )
        .map { Color(it) }

internal fun Color.hexa() = "#%06X".format(toArgb() and 0xFFFFFF)

/** Sélecteur de couleur : nuancier, teinte, saturation, luminosité et code. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ChoixCouleur(titre: String, depart: Color, fermer: () -> Unit, choisir: (Color) -> Unit) {
    val debut = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(depart.toArgb(), it) } }
    var teinte by remember { mutableFloatStateOf(debut[0]) }
    var saturation by remember { mutableFloatStateOf(debut[1]) }
    var valeur by remember { mutableFloatStateOf(debut[2]) }
    val couleur = Color(android.graphics.Color.HSVToColor(floatArrayOf(teinte, saturation, valeur)))
    var code by remember { mutableStateOf(depart.hexa()) }
    fun prendre(c: Color) {
        val h = FloatArray(3).also { android.graphics.Color.colorToHSV(c.toArgb(), it) }
        teinte = h[0]
        saturation = h[1]
        valeur = h[2]
    }
    RemapperDialog(
        onDismissRequest = fermer,
        title = { Text(titre) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    Modifier.fillMaxWidth()
                        .height(52.dp)
                        .clip(TileShape)
                        .background(couleur)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, TileShape))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    nuancier.forEach { c ->
                        Pastille(c, c.toArgb() == couleur.toArgb(), c.hexa()) {
                            prendre(c)
                            code = c.hexa()
                        }
                    }
                }
                @Composable
                fun reglage(nom: String, v: Float, max: Float, degrade: List<Color>, change: (Float) -> Unit) {
                    Column {
                        Text(nom, style = MaterialTheme.typography.labelMedium)
                        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Brush.horizontalGradient(degrade)))
                        Slider(
                            v,
                            {
                                change(it)
                                code = Color(android.graphics.Color.HSVToColor(floatArrayOf(teinte, saturation, valeur))).hexa()
                            },
                            Modifier.semantics { contentDescription = nom },
                            valueRange = 0f..max)
                    }
                }
                val pure = Color(android.graphics.Color.HSVToColor(floatArrayOf(teinte, 1f, 1f)))
                reglage(
                    tr("Teinte"),
                    teinte,
                    360f,
                    (0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f % 360f, 1f, 1f))) }) {
                        teinte = it
                    }
                reglage(tr("Saturation"), saturation, 1f, listOf(Color.White, pure)) { saturation = it }
                reglage(tr("Luminosité"), valeur, 1f, listOf(Color.Black, pure)) { valeur = it }
                OutlinedTextField(
                    code,
                    { saisie ->
                        code = saisie.take(7)
                        val propre = if (saisie.startsWith("#")) saisie else "#$saisie"
                        if (Regex("#[0-9A-Fa-f]{6}").matches(propre))
                            prendre(Color(android.graphics.Color.parseColor(propre)))
                    },
                    Modifier.fillMaxWidth(),
                    label = { Text(tr("Code couleur")) },
                    singleLine = true)
            }
        },
        confirmButton = {
            PrimaryButton(
                tr("Choisir"),
                {
                    choisir(couleur)
                    fermer()
                })
        },
        dismissButton = { TextButton(fermer) { Text(tr("Annuler")) } },
    )
}

@Composable
internal fun Pastille(couleur: Color, choisie: Boolean, nom: String, clic: () -> Unit) {
    Box(
        Modifier.size(38.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = clic)
            .semantics { contentDescription = nom + if (choisie) tr(", choisie") else "" }
            .border(
                if (choisie) 3.dp else 1.dp,
                if (choisie) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outlineVariant,
                CircleShape)
            .padding(if (choisie) 5.dp else 3.dp)
            .clip(CircleShape)
            .background(couleur))
}

/** La section « Apparence de l’app » des paramètres. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReglagesApparence() {
    val c = LocalContext.current
    var choix by remember { mutableStateOf(false) }
    val origine = Color(0xFF3B82F6)
    Panel {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(tr("Couleur principale"), style = MaterialTheme.typography.titleSmall)
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Pastille(origine, Apparence.accent == 0, tr("Bleu d’origine")) { Apparence.regler(c, accent = 0) }
                nuancier.take(13).forEach { n ->
                    Pastille(n, Apparence.accent == n.toArgb(), n.hexa()) { Apparence.regler(c, accent = n.toArgb()) }
                }
            }
            SecondaryButton(tr("Autre couleur"), { choix = true })
            Text(tr("Mode"), style = MaterialTheme.typography.titleSmall)
            ChoixCourt(listOf(Apparence.AUTO, Apparence.CLAIR, Apparence.SOMBRE).map { it to fr(it) }, Apparence.mode) {
                Apparence.regler(c, mode = it)
            }
        }
        RowDivider()
        SettingRow(
            tr("Noir complet"),
            tr("Remplace le gris par du noir en mode sombre, idéal sur un écran OLED"),
            { Apparence.regler(c, noir = !Apparence.noir) },
            checked = Apparence.noir,
            icon = R.drawable.action_nightlight,
            trailing = { Switch(Apparence.noir, onCheckedChange = null) })
        RowDivider()
        SettingRow(
            tr("Contour des blocs"),
            onClick = { Apparence.regler(c, contour = !Apparence.contour) },
            checked = Apparence.contour,
            icon = R.drawable.action_view_agenda,
            trailing = { Switch(Apparence.contour, onCheckedChange = null) })
        RowDivider()
        SettingRow(
            tr("Barre du bas sans texte"),
            onClick = { Apparence.regler(c, icones = !Apparence.icones) },
            checked = Apparence.icones,
            icon = R.drawable.action_menu,
            trailing = { Switch(Apparence.icones, onCheckedChange = null) })
        RowDivider()
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Text(tr("Arrondi des blocs · {0}", Apparence.arrondi), style = MaterialTheme.typography.titleSmall)
            Slider(
                Apparence.arrondi.toFloat(),
                { Apparence.regler(c, arrondi = it.roundToInt()) },
                Modifier.semantics { contentDescription = tr("Arrondi des blocs") },
                valueRange = 0f..40f)
            Text(tr("Taille du texte · {0} %", (Apparence.texte * 100).roundToInt()), style = MaterialTheme.typography.titleSmall)
            Slider(
                Apparence.texte,
                { Apparence.regler(c, texte = (it * 20).roundToInt() / 20f) },
                Modifier.semantics { contentDescription = tr("Taille du texte") },
                valueRange = .8f..1.4f)
        }
        if (Apparence.accent != 0 || Apparence.arrondi != Apparence.ARRONDI || Apparence.texte != 1f || Apparence.noir || Apparence.contour || Apparence.icones) {
            RowDivider()
            SettingRow(tr("Rétablir l’apparence d’origine"), onClick = { Apparence.reinitialiser(c) }, icon = R.drawable.action_replay)
        }
    }
    if (choix)
        ChoixCouleur(
            tr("Couleur principale"),
            if (Apparence.accent == 0) origine else Color(Apparence.accent),
            { choix = false },
        ) {
            Apparence.regler(c, accent = it.toArgb())
        }
}
