package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.tr
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.QuietText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Un thème réunit tout ce qui touche à l’apparence de l’écran arrière. Les connexions, jetons, apps
 * et actions n’en font jamais partie : un thème peut donc se partager sans rien révéler d’autre.
 */
internal object Themes {
    private const val FORMAT = "tenno-ecran-arriere-theme"
    private const val MAX = 200 * 1024

    private val cles =
        setOf(
            "scene", "effect", "sceneSpeed", "framing", "playback", "clipStart", "clipEnd", "backdrop", "finish",
            "CRT lines", "Table lights", "Tilt parallax", "font", "format", "Seconds", "Show date",
            "Battery percentage", "Glance clock", "dateFormat", "elements", "size", "art", "launcher", "columns",
            "appLabels", "noteSize", "lensRings", "wallpaperRings", "lensX", "lensY1", "lensY2", "lensRadius", "fondZoom", "fondX", "fondY",
            "dimFace", "AOD date", "AOD battery", "AOD weather", "AOD badges", "Edge glow",
        )
    private val prefixes = listOf("color.", "hex.", "clock", "html", "filtre", "voile", "vignette", "degrade", "bouton", "feuille")
    // Un thème reçu ne doit pas donner d’accès à Internet à une page.
    private val jamais = listOf("htmlInternet", "htmlSon", "htmlDonnees", "htmlVersion")

    private fun concerne(cle: String) = jamais.none { cle.startsWith(it) } && (cle in cles || prefixes.any { cle.startsWith(it) })

    private fun prefs(c: Context) = c.getSharedPreferences("themes_arriere", Context.MODE_PRIVATE)

    fun noms(c: Context): List<String> = prefs(c).all.keys.sortedBy { it.lowercase() }

    fun capturer(s: DashboardStore): JSONObject =
        JSONObject().apply {
            s.prefs.all.forEach { (k, v) -> if (concerne(k) && (v is String || v is Boolean)) put(k, v) }
        }

    fun enregistrer(s: DashboardStore, nom: String) =
        prefs(s.context).edit().putString(nom.trim().take(60), capturer(s).toString()).apply()

    fun supprimer(c: Context, nom: String) = prefs(c).edit().remove(nom).apply()

    fun lire(c: Context, nom: String): JSONObject? =
        prefs(c).getString(nom, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    /** Remplace l’apparence en une seule fois, pour que l’écran ne passe pas par des états intermédiaires. */
    fun appliquer(s: DashboardStore, theme: JSONObject) {
        val e = s.prefs.edit()
        s.prefs.all.keys.filter(::concerne).forEach { e.remove(it) }
        theme.keys().forEach { k ->
            if (concerne(k))
                when (val v = theme.get(k)) {
                    is Boolean -> e.putBoolean(k, v)
                    is String -> e.putString(k, v)
                }
        }
        e.apply()
        applyToWallpaper(s.context, true)
    }

    /** Les images et polices choisies sur ce téléphone n’existent pas ailleurs : elles ne partent pas. */
    fun exporter(s: DashboardStore, nom: String): String {
        val t = capturer(s)
        listOf("backdrop", "font", "htmlFond").forEach(t::remove)
        t.keys().asSequence().toList().filter { it.startsWith("htmlOpt.") }.forEach(t::remove)
        if (t.has("elements"))
            t.put(
                "elements",
                JSONArray(s.elements().map { (if (it.genre == "Image") it.copy(texte = "") else it).json() }).toString())
        return JSONObject().put("format", FORMAT).put("version", 1).put("nom", nom).put("apparence", t).toString(2)
    }

    fun importer(c: Context, texte: String): String {
        require(texte.length <= MAX) { tr("Ce fichier est trop gros pour un thème") }
        val o = runCatching { JSONObject(texte) }.getOrNull() ?: error(tr("Ce fichier n’est pas un thème"))
        require(o.optString("format") == FORMAT) { tr("Ce fichier n’est pas un thème") }
        val source = o.getJSONObject("apparence")
        val propre = JSONObject()
        source.keys().forEach { k ->
            val v = source.get(k)
            if (concerne(k) && (v is String || v is Boolean)) propre.put(k, v)
        }
        val nom = o.optString("nom").trim().take(60).ifBlank { tr("Thème importé") }
        prefs(c).edit().putString(nom, propre.toString()).apply()
        return nom
    }

    private fun theme(vararg paires: Pair<String, Any>) = JSONObject().apply { paires.forEach { (k, v) -> put(k, v) } }

    private fun couleurs(vararg paires: Pair<String, String>) =
        paires.flatMap { (k, v) -> listOf("color.$k" to "Custom", "hex.$k" to v) }.toTypedArray()

    private fun textes(vararg e: Element) = JSONArray(e.map { it.json() }).toString()

    val PRETS: Map<String, () -> JSONObject> =
        linkedMapOf(
            "Nuit OLED" to
                {
                    theme(
                        "scene" to "Solid color", "Glance clock" to true, "clockFace" to "Empilée", "clockSize" to "150",
                        "clockPlaque" to false, "clockWeight" to "Fine",
                        *couleurs("Background" to "#000000", "Clock" to "#FFFFFF", "Clock accent" to "#6E7681"))
                },
            "Néon" to
                {
                    theme(
                        "scene" to "Grille néon", "Glance clock" to true, "clockFace" to "Rétro", "clockSize" to "130",
                        "clockPlaque" to false, "clockY" to "86", "Show date" to false, "Battery percentage" to false,
                        *couleurs("Fond 1" to "#080414", "Fond 2" to "#22E6FF", "Fond 3" to "#FF2E88", "Clock" to "#FFFFFF"))
                },
            "Aurore boréale" to
                {
                    theme(
                        "scene" to "Aurore boréale", "sceneSpeed" to "Slow", "Glance clock" to true, "clockFace" to "Digital",
                        "clockSize" to "190", "clockWeight" to "Fine", "clockPlaque" to false, "clockY" to "78",
                        "clockShadow" to true, "dateFormat" to "Longue",
                        *couleurs("Fond 1" to "#040914", "Fond 2" to "#2BE0A4", "Fond 3" to "#8A5CFF", "Clock" to "#F4FFFB"))
                },
            "Coucher de soleil" to
                {
                    theme(
                        "scene" to DEGRADE, "degradeAngle" to "80", "Glance clock" to true, "clockFace" to "En lettres",
                        "clockSize" to "130", "clockPlaque" to false, "clockFont" to "Serif",
                        *couleurs("Fond 1" to "#2B1055", "Fond 2" to "#D53369", "Fond 3" to "#FFB56B", "Clock" to "#FFF6E9"))
                },
            "Lave" to
                {
                    theme(
                        "scene" to "Lave", "sceneSpeed" to "Slow", "Glance clock" to true, "clockFace" to "Arcs",
                        "clockSize" to "150", "clockPlaqueOpacite" to "55",
                        *couleurs("Fond 1" to "#14060A", "Fond 2" to "#FF5A1F", "Fond 3" to "#FFD166", "Clock" to "#FFFFFF"))
                },
            "Affiche" to
                {
                    theme(
                        "scene" to "Solid color", "Glance clock" to false,
                        "elements" to
                            textes(
                                Element("a", texte = "{hh}", x = 53f, y = 44f, taille = 120f, couleur = "#F2EDE4", graisse = "Noire", espacement = -4f),
                                Element("b", texte = "{mm}", x = 86f, y = 58f, taille = 76f, couleur = "#F26B3A", graisse = "Noire", espacement = -3f),
                                Element("c", texte = "{date}", x = 64f, y = 92f, taille = 12f, couleur = "#F2EDE4", graisse = "Moyenne", espacement = 1f)),
                        *couleurs("Background" to "#17324D"))
                },
        )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReglagesThemes(s: DashboardStore) {
    val portee = rememberCoroutineScope()
    var version by remember { mutableIntStateOf(0) }
    var nom by remember { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    var avant by remember { mutableStateOf<JSONObject?>(null) }
    val noms = remember(version) { Themes.noms(s.context) }
    fun appliquer(t: JSONObject) {
        avant = Themes.capturer(s)
        Themes.appliquer(s, t)
    }
    val exporter =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null)
                portee.launch {
                    message = resultMessage {
                        val texte = Themes.exporter(s, nom.ifBlank { tr("Mon thème") })
                        withContext(Dispatchers.IO) {
                            (s.context.contentResolver.openOutputStream(uri, "wt") ?: error(tr("Impossible d’écrire ce fichier")))
                                .bufferedWriter()
                                .use { it.write(texte) }
                        }
                        tr("Thème exporté")
                    }
                }
        }
    val importer =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                portee.launch {
                    message = resultMessage {
                        val nouveau =
                            withContext(Dispatchers.IO) {
                                val texte =
                                    (s.context.contentResolver.openInputStream(uri) ?: error(tr("Impossible d’ouvrir ce fichier")))
                                        .use { flux ->
                                            val octets = ByteArray(200 * 1024 + 1)
                                            var n = 0
                                            while (n < octets.size) {
                                                val lu = flux.read(octets, n, octets.size - n)
                                                if (lu < 0) break
                                                n += lu
                                            }
                                            String(octets, 0, n)
                                        }
                                Themes.importer(s.context, texte)
                            }
                        version++
                        tr("« {0} » ajouté à vos thèmes", nouveau)
                    }
                }
        }
    if (message.isNotEmpty()) QuietText(message, Modifier.padding(horizontal = 9.dp))
    avant?.let { a ->
        FilledTonalButton({
            Themes.appliquer(s, a)
            avant = null
        }) {
            Text(tr("Revenir à l’apparence précédente"))
        }
    }
    Section(tr("Thèmes prêts à l’emploi")) {
        Grille(Themes.PRETS.entries.toList(), 2) { (titre, t) ->
            val apparence = remember(titre) { t() }
            VignetteTheme(titre, apparence) { appliquer(apparence) }
        }
    }
    Section(tr("Mes thèmes")) {
        noms.forEach { n ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(n, Modifier.weight(1f).padding(start = 9.dp), style = MaterialTheme.typography.titleSmall)
                TextButton({ Themes.lire(s.context, n)?.let(::appliquer) }) { Text(tr("Appliquer")) }
                TextButton({
                    Themes.supprimer(s.context, n)
                    version++
                }) {
                    Text(tr("Supprimer"))
                }
            }
        }
        OutlinedTextField(
            nom, { nom = it.take(60) }, Modifier.fillMaxWidth(), label = { Text(tr("Nom du thème")) }, singleLine = true)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button(
                {
                    Themes.enregistrer(s, nom)
                    version++
                    message = tr("Thème enregistré")
                },
                enabled = nom.isNotBlank()) {
                    Text(tr("Enregistrer l’apparence actuelle"))
                }
            TextButton({ exporter.launch("theme-ecran-arriere.json") }) { Text(tr("Exporter")) }
            TextButton({ importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) }) {
                Text(tr("Importer"))
            }
        }
        QuietText(
            tr("Le fichier exporté ne contient ni vos images, ni vos polices, ni vos pages HTML."),
            Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
    }
}
