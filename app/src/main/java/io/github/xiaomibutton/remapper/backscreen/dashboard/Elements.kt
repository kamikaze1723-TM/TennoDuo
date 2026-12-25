package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.ParLangue
import io.github.xiaomibutton.remapper.fr
import io.github.xiaomibutton.remapper.tr
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadata
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.xiaomibutton.remapper.ChoixCouleur
import io.github.xiaomibutton.remapper.Pastille
import io.github.xiaomibutton.remapper.QuietText
import io.github.xiaomibutton.remapper.backscreen.battery.ChargingStatus
import io.github.xiaomibutton.remapper.hexa
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal const val MAX_ELEMENTS = 16

/** Un texte, une image ou une jauge posé librement sur le fond. Position en % de l’écran. */
internal data class Element(
    val id: String,
    val genre: String = "Texte",
    val texte: String = "{heure}",
    val x: Float = 60f,
    val y: Float = 50f,
    val taille: Float = 24f,
    val couleur: String = "#FFFFFF",
    val opacite: Float = 100f,
    val rotation: Float = 0f,
    val police: String = "Système",
    val graisse: String = "Moyenne",
    val espacement: Float = 0f,
    val ombre: Boolean = false,
    val plaque: String = "",
    val visible: Boolean = true,
) {
    fun json(): JSONObject =
        JSONObject()
            .put("id", id)
            .put("genre", genre)
            .put("texte", texte)
            .put("x", x.toDouble())
            .put("y", y.toDouble())
            .put("taille", taille.toDouble())
            .put("couleur", couleur)
            .put("opacite", opacite.toDouble())
            .put("rotation", rotation.toDouble())
            .put("police", police)
            .put("graisse", graisse)
            .put("espacement", espacement.toDouble())
            .put("ombre", ombre)
            .put("plaque", plaque)
            .put("visible", visible)

    companion object {
        val GENRES = listOf("Texte", "Anneau de batterie", "Barre de batterie", "Barre des secondes", "Image")

        fun lire(o: JSONObject): Element {
            fun nombre(cle: String, defaut: Double, min: Double, max: Double) =
                o.optDouble(cle, defaut).let { if (it.isFinite()) it.coerceIn(min, max) else defaut }.toFloat()
            return Element(
                o.getString("id"),
                o.optString("genre", "Texte"),
                o.optString("texte").take(2000),
                nombre("x", 50.0, 0.0, 100.0),
                nombre("y", 50.0, 0.0, 100.0),
                nombre("taille", 24.0, 4.0, 220.0),
                o.optString("couleur", "#FFFFFF"),
                nombre("opacite", 100.0, 0.0, 100.0),
                nombre("rotation", 0.0, -180.0, 180.0),
                o.optString("police", "Système"),
                o.optString("graisse", "Moyenne"),
                nombre("espacement", 0.0, -5.0, 30.0),
                o.optBoolean("ombre"),
                o.optString("plaque"),
                o.optBoolean("visible", true),
            )
        }
    }
}

internal fun DashboardStore.elements(): List<Element> =
    runCatching {
        JSONArray(value("elements", "[]")).let { a -> (0 until minOf(a.length(), MAX_ELEMENTS)).map { Element.lire(a.getJSONObject(it)) } }
    }
        .getOrDefault(emptyList())
        .distinctBy { it.id }

internal fun DashboardStore.enregistrerElements(liste: List<Element>) =
    set("elements", JSONArray().apply { liste.take(MAX_ELEMENTS).forEach { put(it.json()) } }.toString())

internal fun DashboardStore.changerElement(id: String, change: (Element) -> Element) =
    enregistrerElements(elements().map { if (it.id == id) change(it) else it })

internal fun couleurDe(code: String, defaut: Color = Color.White): Color =
    runCatching { Color(android.graphics.Color.parseColor(code)) }.getOrDefault(defaut)

internal val VARIABLES by ParLangue {
    listOf(
        "{heure}" to tr("Heure"),
        "{hh}" to tr("Heures seules"),
        "{mm}" to tr("Minutes"),
        "{ss}" to tr("Secondes"),
        "{lettres}" to tr("Heure en lettres"),
        "{date}" to tr("Date longue"),
        "{jour}" to tr("Jour"),
        "{jj}" to tr("Numéro du jour"),
        "{mois}" to tr("Mois"),
        "{annee}" to tr("Année"),
        "{batterie}" to tr("Batterie"),
        "{charge}" to tr("État de charge"),
        "{titre}" to tr("Titre en lecture"),
        "{artiste}" to tr("Artiste"),
        "{meteo}" to tr("Météo"),
        "{alarme}" to tr("Prochaine alarme"),
        "{salut}" to tr("Salutation"),
        "{format:HH'h'mm}" to tr("Format libre"),
    ) }

private val variable = Regex("""\{(format:[^}]{1,40}|[a-z]+)\}""")

/** Remplace les variables de [modele] ; une variable inconnue reste telle quelle. */
internal fun remplir(modele: String, valeur: (String) -> String?): String =
    variable.replace(modele) { m -> valeur(m.groupValues[1]) ?: m.value }

@Composable
internal fun Elements(s: DashboardStore, lit: Boolean, locked: Boolean) {
    val liste = s.elements().filter { it.visible }
    if (liste.isEmpty()) return
    val textes = liste.filter { it.genre == "Texte" }.joinToString(" ") { it.texte }
    val rapide = "{ss}" in textes || "{format:" in textes || liste.any { it.genre == "Barre des secondes" }
    val maintenant by
        produceState(System.currentTimeMillis(), lit, rapide) {
            while (true) {
                value = System.currentTimeMillis()
                val pas = if (rapide && lit) 1_000L else 60_000L
                delay(pas - value % pas + 5)
            }
        }
    val niveau by
        produceState(battery(s.context) to ChargingStatus.isPlugged(s.context), lit) {
            while (true) {
                value = battery(s.context) to ChargingStatus.isPlugged(s.context)
                delay(if (lit) 5_000 else 60_000)
            }
        }
    // Les titres restent privés quand le téléphone est verrouillé.
    val musique = if (!locked && ("{titre}" in textes || "{artiste}" in textes)) enLecture(s) else null
    val meteo = if ("{meteo}" in textes) reading(s.value("city") to s.value("units"), 900000) { weather(s) }.value else null
    fun valeur(cle: String): String? =
        when (cle) {
            "heure" -> date(if (vingtQuatreHeures(s)) "HH:mm" else "h:mm", maintenant)
            "hh" -> date(if (vingtQuatreHeures(s)) "HH" else "h", maintenant)
            "mm" -> date("mm", maintenant)
            "ss" -> date("ss", maintenant)
            "lettres" -> heureEnLettres(date("H", maintenant).toInt(), date("m", maintenant).toInt())
            "date" -> date(tr("EEEE d MMMM"), maintenant)
            "jour" -> date("EEEE", maintenant)
            "jj" -> date("d", maintenant)
            "mois" -> date("MMMM", maintenant)
            "annee" -> date("yyyy", maintenant)
            "batterie" -> "${niveau.first} %"
            "charge" -> if (niveau.second) tr("En charge") else ""
            "titre" -> musique?.first.orEmpty()
            "artiste" -> musique?.second.orEmpty()
            "meteo" -> meteo?.getOrNull()?.label.orEmpty()
            "alarme" -> nextAlarm(s.context)
            "salut" -> date("H", maintenant).toInt().let { if (it in 5..17) tr("Bonjour") else tr("Bonsoir") }
            else -> if (cle.startsWith("format:")) date(cle.removePrefix("format:"), maintenant) else null
        }
    // La taille ne suit pas le réglage de police du téléphone : elle est choisie ici, au point près.
    val densite = LocalDensity.current.density
    CompositionLocalProvider(LocalDensity provides Density(densite, 1f)) {
        Box(Modifier.fillMaxSize()) {
            liste.forEach { e ->
                key(e.id) {
                    Box(
                        // x et y donnent le centre de l’élément, qui peut dépasser des bords.
                        Modifier.layout { mesure, limites ->
                                val p = mesure.measure(limites.copy(minWidth = 0, minHeight = 0))
                                layout(limites.maxWidth, limites.maxHeight) {
                                    p.place(
                                        (limites.maxWidth * e.x / 100f - p.width / 2f).roundToInt(),
                                        (limites.maxHeight * e.y / 100f - p.height / 2f).roundToInt(),
                                    )
                                }
                            }
                            .rotate(e.rotation)
                            .alpha(e.opacite / 100f)
                    ) {
                        when (e.genre) {
                            "Anneau de batterie" -> AnneauElement(e, niveau.first / 100f)
                            "Barre de batterie" -> BarreElement(e, niveau.first / 100f)
                            "Barre des secondes" -> BarreElement(e, (maintenant / 1000 % 60) / 60f)
                            "Image" -> ImageElement(s, e)
                            else -> TexteElement(e, remplir(e.texte, ::valeur))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun enLecture(s: DashboardStore): Pair<String, String> {
    val lecteur = player(s)
    val piste by
        reading(lecteur, 2_000) {
            lecteur?.metadata?.let {
                it.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty() to
                    it.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty()
            }
        }
    return piste?.getOrNull() ?: ("" to "")
}

@Composable
private fun TexteElement(e: Element, texte: String) {
    if (texte.isBlank()) return
    val fond =
        if (e.plaque.isBlank()) Modifier
        else
            Modifier.background(couleurDe(e.plaque, Color.Black), RoundedCornerShape((e.taille * .4f).dp))
                .padding(horizontal = (e.taille * .4f).dp, vertical = (e.taille * .18f).dp)
    Text(
        texte,
        fond,
        style =
            TextStyle(
                color = couleurDe(e.couleur),
                fontSize = e.taille.sp,
                lineHeight = (e.taille * 1.14f).sp,
                letterSpacing = e.espacement.sp,
                fontWeight = graisse(e.graisse),
                fontFamily = police(e.police),
                textAlign = TextAlign.Center,
                shadow =
                    if (e.ombre) Shadow(Color.Black.copy(alpha = .7f), Offset(0f, e.taille * .08f), e.taille * .3f) else null,
            ),
    )
}

@Composable
private fun AnneauElement(e: Element, part: Float) {
    val c = couleurDe(e.couleur)
    Canvas(Modifier.size(e.taille.dp)) {
        val w = size.minDimension * .11f
        val o = Offset(w / 2, w / 2)
        val t = Size(size.width - w, size.height - w)
        drawArc(c.copy(alpha = .2f), 0f, 360f, false, o, t, style = Stroke(w))
        drawArc(c, -90f, 360 * part.coerceIn(0f, 1f), false, o, t, style = Stroke(w, cap = StrokeCap.Round))
    }
}

@Composable
private fun BarreElement(e: Element, part: Float) {
    val c = couleurDe(e.couleur)
    Canvas(Modifier.size((e.taille * 4).dp, (e.taille * .22f).coerceAtLeast(2f).dp)) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(c.copy(alpha = .22f), cornerRadius = r)
        drawRoundRect(c, size = Size((size.width * part.coerceIn(0f, 1f)).coerceAtLeast(size.height), size.height), cornerRadius = r)
    }
}

@Composable
private fun ImageElement(s: DashboardStore, e: Element) {
    val image by
        produceState<Bitmap?>(null, e.texte) {
            value =
                if (!e.texte.startsWith("content:")) null
                else withContext(Dispatchers.IO) { runCatching { decode(s.context, Uri.parse(e.texte)) }.getOrNull() }
        }
    image?.let {
        Image(
            it.asImageBitmap(),
            null,
            Modifier.width((e.taille * 2).dp).clip(RoundedCornerShape((e.espacement.coerceAtLeast(0f)).dp)),
            contentScale = ContentScale.FillWidth,
        )
    }
}

/** Un curseur relié à un réglage enregistré. */
@Composable
internal fun Curseur(
    s: DashboardStore,
    cle: String,
    titre: String,
    defaut: Float,
    plage: ClosedFloatingPointRange<Float>,
    unite: String = "",
) = CurseurLibre(titre, s.nombre(cle, defaut), plage, unite) { s.set(cle, "${it.roundToInt()}") }

@Composable
internal fun CurseurLibre(
    titre: String,
    valeur: Float,
    plage: ClosedFloatingPointRange<Float>,
    unite: String = "",
    entier: Boolean = true,
    change: (Float) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 9.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(titre, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text(
                (if (entier) "${valeur.roundToInt()}" else "%.2f".format(valeur)) + unite,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            valeur.coerceIn(plage.start, plage.endInclusive),
            change,
            Modifier.semantics { contentDescription = titre },
            valueRange = plage)
    }
}

@Composable
internal fun LigneCouleur(titre: String, couleur: Color, change: (Color) -> Unit) {
    var ouvert by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(titre, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Text(couleur.hexa(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Pastille(couleur, false, tr("Modifier : {0}", titre)) { ouvert = true }
    }
    if (ouvert) ChoixCouleur(titre, couleur, { ouvert = false }, change)
}

/** Éditeur des éléments. L’élément ouvert se déplace aussi au doigt dans l’aperçu. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReglagesElements(s: DashboardStore, choisi: String, choisir: (String) -> Unit) {
    val liste = s.elements()
    val e = liste.find { it.id == choisi }
    var cible by remember { mutableStateOf("") }
    val image =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                runCatching {
                    s.context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                    .onSuccess { s.changerElement(cible) { it.copy(texte = uri.toString()) } }
        }
    if (e == null) {
        Section(tr("Éléments sur le fond")) {
            if (liste.isEmpty())
                QuietText(tr("Posez l’heure, une phrase, la batterie ou une image où vous voulez."), Modifier.padding(9.dp))
            liste.forEach { x ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ choisir(x.id) }, Modifier.weight(1f)) {
                        Text(
                            if (x.genre == "Texte") x.texte.replace('\n', ' ').ifBlank { tr("Texte vide") } else fr(x.genre),
                            Modifier.weight(1f),
                            maxLines = 1)
                    }
                    Switch(x.visible, { on -> s.changerElement(x.id) { it.copy(visible = on) } })
                }
            }
        }
        if (liste.size < MAX_ELEMENTS)
            Section(tr("Ajouter")) {
                FlowRow(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Element.GENRES.forEach { genre ->
                        FilledTonalButton({
                            val nouveau =
                                Element(
                                    java.util.UUID.randomUUID().toString(),
                                    genre,
                                    if (genre == "Texte") "{heure}" else "",
                                    taille = if (genre == "Texte") 32f else 48f)
                            s.enregistrerElements(liste + nouveau)
                            applyToWallpaper(s.context, true)
                            choisir(nouveau.id)
                        }) {
                            Text(fr(genre))
                        }
                    }
                }
            }
        return
    }
    fun changer(change: (Element) -> Element) = s.changerElement(e.id, change)
    Section(e.genre) {
        QuietText(tr("Faites glisser l’élément dans l’aperçu pour le placer."), Modifier.padding(horizontal = 9.dp))
        if (e.genre == "Texte") {
            OutlinedTextField(
                e.texte,
                { t -> changer { it.copy(texte = t.take(400)) } },
                Modifier.fillMaxWidth(),
                label = { Text(tr("Texte")) },
                maxLines = 5)
            SettingsDisclosure(tr("Insérer une information")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    VARIABLES.forEach { (code, nom) ->
                        AssistChip({ changer { it.copy(texte = (it.texte + code).take(400)) } }, { Text(nom) })
                    }
                }
                QuietText(tr("Format libre : HH heures, mm minutes, EEEE jour, d numéro, MMMM mois. Le texte fixe va entre apostrophes."))
            }
        }
        if (e.genre == "Image")
            Button({
                cible = e.id
                image.launch(arrayOf("image/*"))
            }) {
                Text(if (e.texte.isBlank()) tr("Choisir une image") else tr("Changer d’image"))
            }
        CurseurLibre(tr("Taille"), e.taille, 6f..180f) { v -> changer { it.copy(taille = v) } }
        if (e.genre != "Image")
            LigneCouleur(tr("Couleur"), couleurDe(e.couleur)) { v -> changer { it.copy(couleur = v.hexa()) } }
        CurseurLibre(tr("Opacité"), e.opacite, 5f..100f, " %") { v -> changer { it.copy(opacite = v) } }
        CurseurLibre(tr("Rotation"), e.rotation, -180f..180f, "°") { v -> changer { it.copy(rotation = v) } }
        if (e.genre == "Image")
            CurseurLibre(tr("Arrondi"), e.espacement, 0f..30f) { v -> changer { it.copy(espacement = v) } }
    }
    if (e.genre == "Texte")
        Section(tr("Style du texte")) {
            Options(tr("Police"), e.police, POLICES) { v -> changer { it.copy(police = v) } }
            Options(tr("Épaisseur"), e.graisse, GRAISSES) { v -> changer { it.copy(graisse = v) } }
            CurseurLibre(tr("Espacement des lettres"), e.espacement, -4f..20f) { v -> changer { it.copy(espacement = v) } }
            DashToggle(tr("Ombre"), e.ombre) { v -> changer { it.copy(ombre = v) } }
            DashToggle(tr("Plaque derrière le texte"), e.plaque.isNotBlank()) { v ->
                changer { it.copy(plaque = if (v) "#1B1B1F" else "") }
            }
            if (e.plaque.isNotBlank())
                LigneCouleur(tr("Couleur de la plaque"), couleurDe(e.plaque)) { v -> changer { it.copy(plaque = v.hexa()) } }
        }
    Section(tr("Position")) {
        CurseurLibre(tr("Horizontale"), e.x, 0f..100f, " %") { v -> changer { it.copy(x = v) } }
        CurseurLibre(tr("Verticale"), e.y, 0f..100f, " %") { v -> changer { it.copy(y = v) } }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton({
                val copie = e.copy(id = java.util.UUID.randomUUID().toString(), y = (e.y + 12).coerceAtMost(100f))
                s.enregistrerElements(liste + copie)
                choisir(copie.id)
            }, enabled = liste.size < MAX_ELEMENTS) {
                Text(tr("Dupliquer"))
            }
            TextButton({ s.enregistrerElements(shift(liste, e, 1)) }, enabled = liste.last() != e) { Text(tr("Premier plan")) }
            TextButton({
                s.enregistrerElements(liste - e)
                choisir("")
            }) {
                Text(tr("Supprimer"))
            }
            TextButton({ choisir("") }) { Text(tr("Tous les éléments")) }
        }
    }
}
