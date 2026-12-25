package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.tr
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun LauncherSettings(s: DashboardStore) {
    var picker by remember { mutableStateOf(false) }
    val apps = s.strings("apps")
    Section(tr("Apps épinglées")) {
        OverlayToggle(s, Page.APPS)
        Button({ picker = true }) { Text(tr("Choisir les apps épinglées")) }
        if (apps.isNotEmpty()) {
            DashToggle(tr("Balayer vers le haut pour ouvrir les apps"), s.flag("edgeLauncher", true)) {
                s.set("edgeLauncher", it)
            }
        }
    }
    Section {
        SettingsDisclosure(tr("Disposition et clavier")) {
            Options(tr("Disposition"), s.value("launcher", "Grid"), listOf("Grid", "Carousel")) {
                s.set("launcher", it)
            }
            Options(tr("Colonnes"), s.value("columns", "3"), listOf("2", "3", "4")) {
                s.set("columns", it)
            }
            DashToggle(tr("Afficher le nom des apps"), s.flag("appLabels", true)) {
                s.set("appLabels", it)
            }
            DashToggle(tr("Ouvrir le clavier à l’arrière"), s.flag("rearIme", true)) {
                s.set("rearIme", it)
            }
            DashToggle(tr("Clavier arrière compact"), s.flag("compactKeyboard")) { on ->
                s.set("compactKeyboard", on)
                if (on &&
                    io.github.xiaomibutton.remapper.runtime.ButtonAccessibilityService.connected ==
                        null)
                    s.context.startActivity(
                        Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS),
                    )
            }
            Text(
                tr("Utilisez le clavier compact si ce téléphone affiche le clavier système à l’avant."),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
    if (apps.isNotEmpty())
        Section(tr("Affichage par app")) {
            apps.forEach { pkg ->
                key(pkg) {
                    SettingsDisclosure(appLabel(s, pkg)) {
                        Options(
                            tr("Densité"),
                            s.value("dpi.$pkg", "System"),
                            listOf("System", "160", "200", "240", "280", "320", "360"),
                        ) {
                            s.set("dpi.$pkg", it)
                        }
                        Options(
                            tr("Largeur de la fenêtre"),
                            s.value("width.$pkg", "Full"),
                            listOf("Full", "Camera safe", "70%", "85%"),
                        ) {
                            s.set("width.$pkg", it)
                        }
                        Row {
                            TextButton(
                                { s.save("apps", shift(apps, pkg, -1)) },
                                enabled = apps.first() != pkg) {
                                    Text(tr("Avancer"))
                                }
                            TextButton({ s.save("apps", apps - pkg) }) { Text(tr("Désépingler")) }
                        }
                    }
                }
            }
        }
    if (picker) {
        var query by remember { mutableStateOf("") }
        val choices by
            produceState(emptyList<Pair<String, String>>()) {
                value =
                    withContext(Dispatchers.IO) {
                        val pm = s.context.packageManager
                        pm.queryIntentActivities(
                                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER),
                                0,
                            )
                            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
                            .filter { it.first != s.context.packageName }
                            .distinctBy { it.first }
                            .sortedBy { it.second.lowercase() }
                    }
            }
        AlertDialog(
            onDismissRequest = { picker = false },
            title = { Text(tr("Épingler des apps")) },
            text = {
                Column {
                    OutlinedTextField(
                        query,
                        { query = it },
                        label = { Text(tr("Rechercher une app")) },
                        singleLine = true,
                    )
                    LazyColumn(Modifier.heightIn(max = 340.dp)) {
                        items(
                            choices.filter { it.second.contains(query, true) },
                            key = { it.first },
                        ) { (pkg, label) ->
                            DashToggle(label, pkg in apps) { pin ->
                                if (!pin || apps.size < 48)
                                    s.save("apps", if (pin) apps + pkg else apps - pkg)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton({ picker = false }) { Text(tr("Terminé")) } },
        )
    }
}

internal fun appLabel(s: DashboardStore, pkg: String) = runCatching {
    val pm = s.context.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}
    .getOrDefault(pkg)

@Composable
internal fun GlanceSettings(s: DashboardStore, file: (String, String) -> Unit) {
    Section {
        DashToggle(tr("Afficher l’horloge personnalisée"), s.glanceClock()) { on ->
            s.set("Glance clock", on)
            applyToWallpaper(s.context, on)
        }
        if (!s.glanceClock()) return@Section
        ChoixCadran(s)
        Options(
            tr("Format de l’heure"),
            s.value("format", "System"),
            listOf("System", "12 hour", "24 hour"),
        ) {
            s.set("format", it)
        }
        for (key in listOf("Seconds", "Show date", "Battery percentage")) DashToggle(
            key, s.flag(key, key == "Show date" || key == "Battery percentage")) {
                s.set(key, it)
            }
        Button({ file("font", "*/*") }) { Text(tr("Importer une police")) }
        if (s.value("font").isNotEmpty())
            TextButton({ s.set("font", "") }) { Text(tr("Utiliser la police du système")) }
        else Options(tr("Police"), s.value("clockFont", "Système"), POLICES) { s.set("clockFont", it) }
        colorSetting(s, "Clock", title = tr("Couleur de l’horloge"))
        if (s.value("clockFace") in setOf("Empilée", "Arcs"))
            colorSetting(s, "Clock accent", title = tr("Seconde couleur"))
    }
    if (!s.glanceClock()) return
    Section(tr("Taille et position")) {
        Curseur(s, "clockSize", tr("Taille"), 100f, 50f..300f, " %")
        Curseur(s, "clockX", tr("Position horizontale"), 50f, 0f..100f, " %")
        Curseur(s, "clockY", tr("Position verticale"), 50f, 0f..100f, " %")
        Curseur(s, "clockRotation", tr("Rotation"), 0f, -180f..180f, "°")
    }
    Section(tr("Style de l’horloge")) {
        Options(tr("Épaisseur"), s.value("clockWeight", "Moyenne"), GRAISSES) { s.set("clockWeight", it) }
        Curseur(s, "clockSpacing", tr("Espacement"), 0f, -4f..20f)
        DashToggle(tr("Ombre"), s.flag("clockShadow")) { s.set("clockShadow", it) }
        if (s.flag("Show date", true))
            Options(tr("Format de la date"), s.value("dateFormat", "Courte"), FORMATS_DATE.keys.toList()) {
                s.set("dateFormat", it)
            }
        DashToggle(tr("Plaque derrière l’horloge"), s.flag("clockPlaque", true)) { s.set("clockPlaque", it) }
        if (s.flag("clockPlaque", true)) {
            colorSetting(s, "Plaque", title = tr("Couleur de la plaque"))
            Curseur(s, "clockPlaqueOpacite", tr("Opacité de la plaque"), 71f, 5f..100f, " %")
        }
    }
}

@Composable
internal fun BackgroundSettings(s: DashboardStore, file: (String, String) -> Unit) {
    Section {
        val scene = s.value("scene", DashboardStore.WALLPAPER)
        ChoixFond(s)
        if (scene == "Solid color") colorSetting(s, "Background", title = tr("Couleur"))
        if (scene == DEGRADE) {
            Options(tr("Forme"), s.value("degradeForme", "Linéaire"), listOf("Linéaire", "Radial")) { s.set("degradeForme", it) }
            Curseur(s, "degradeAngle", tr("Angle"), 45f, 0f..360f, "°")
            DashToggle(tr("Trois couleurs"), s.flag("degradeTrois", true)) { s.set("degradeTrois", it) }
            DashToggle(tr("Faire tourner le dégradé"), s.flag("degradeAnime")) { s.set("degradeAnime", it) }
        }
        if (scene == DEGRADE || scene in FONDS_ANIMES) {
            colorSetting(s, "Fond 1", title = if (scene == DEGRADE) tr("Première couleur") else tr("Couleur du fond"))
            colorSetting(s, "Fond 2", title = if (scene == DEGRADE) tr("Deuxième couleur") else tr("Couleur principale"))
            if (scene != DEGRADE || s.flag("degradeTrois", true))
                colorSetting(s, "Fond 3", title = if (scene == DEGRADE) tr("Troisième couleur") else tr("Couleur secondaire"))
        }
        if (scene in setOf("Silk", "Clay waves", "Soft metal") ||
            scene in FONDS_ANIMES ||
            (scene == DEGRADE && s.flag("degradeAnime")))
            Options(
                tr("Vitesse de l’animation"),
                s.value("sceneSpeed", "Medium"),
                listOf("Slow", "Medium", "Fast")) {
                    s.set("sceneSpeed", it)
                }
        if (scene in setOf("Silk", "Clay waves", "Soft metal")) colorSetting(s, "Live wallpaper color")
        if (scene == "Photo" || scene == "Video") {
            Button({ file("backdrop", if (scene == "Video") "video/*" else "image/*") }) {
                Text(if (scene == "Video") tr("Choisir une vidéo") else tr("Choisir une photo"))
            }
            Options(tr("Cadrage"), s.value("framing", "Crop"), listOf("Crop", "Fit")) {
                s.set("framing", it)
            }
            Curseur(s, "fondZoom", tr("Zoom"), 100f, 50f..300f, " %")
            Curseur(s, "fondX", tr("Décalage horizontal"), 0f, -60f..60f, " %")
            Curseur(s, "fondY", tr("Décalage vertical"), 0f, -60f..60f, " %")
        }
        if (scene == "Video") {
            Options(
                tr("Lecture de la vidéo"),
                s.value("playback", "Loop"),
                listOf("Loop", "Once", "Ping-pong", "Reverse")) {
                    s.set("playback", it)
                }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Field(s, "clipStart", tr("Début (s)"), "0", Modifier.weight(1f))
                Field(s, "clipEnd", tr("Fin (s)"), modifier = Modifier.weight(1f))
            }
        }
    }
    if (s.value("scene") == SCENE_HTML) ReglagesFondHtml(s)
    Section(tr("Retouches")) {
        Curseur(s, "filtreLuminosite", tr("Luminosité"), 100f, 20f..180f, " %")
        SettingsDisclosure(tr("Contraste, couleurs et flou")) {
            Curseur(s, "filtreContraste", tr("Contraste"), 100f, 40f..200f, " %")
            Curseur(s, "filtreSaturation", tr("Saturation"), 100f, 0f..220f, " %")
            Curseur(s, "filtreTeinte", tr("Teinte"), 0f, -180f..180f, "°")
            Curseur(s, "filtreFlou", tr("Flou"), 0f, 0f..30f)
        }
        SettingsDisclosure(tr("Voile et vignette")) {
            Curseur(s, "voileOpacite", tr("Voile de couleur"), 0f, 0f..90f, " %")
            colorSetting(s, "Voile", title = tr("Couleur du voile"))
            Curseur(s, "vignette", tr("Vignette"), 0f, 0f..100f, " %")
        }
        TextButton({
            listOf("filtreLuminosite", "filtreContraste", "filtreSaturation", "filtreTeinte", "filtreFlou", "voileOpacite", "vignette")
                .forEach(s::remove)
        }) {
            Text(tr("Annuler les retouches"))
        }
    }
    Section {
        SettingsDisclosure(tr("Effets du fond d’écran")) {
            Options(
                tr("Effet météo"),
                s.value("effect", "Off"),
                listOf("Off", "Automatic", "Rain", "Snow", "Storm")) {
                    s.set("effect", it)
                }
            for (effect in listOf("Table lights", "Tilt parallax", "CRT lines")) DashToggle(
                effect, s.flag(effect)) {
                    s.set(effect, it)
                }
            Options(tr("Finition des cartes"), s.value("finish", "Flat"), listOf("Flat", "Glass")) {
                s.set("finish", it)
            }
        }
    }
}

@Composable
internal fun AmbientSettings(s: DashboardStore) {
    Section {
        DashToggle("Pocket mode", s.pocketMode()) { on ->
            s.set("Pocket mode", on)
            applyToWallpaper(s.context, on)
        }
        DashToggle("Always-on", s.flag("Always-on")) { on ->
            s.set("Always-on", on)
            applyToWallpaper(s.context, on)
        }
        Options(tr("Délai d’inactivité (secondes)"), s.value("idle", "30"), listOf("10", "30", "60", "120")) {
            s.set("idle", it)
        }
        if (!s.flag("Always-on")) return@Section
        for (key in listOf("AOD date", "AOD battery", "AOD weather", "AOD badges", "Edge glow")) {
            DashToggle(key, s.flag(key, key == "AOD date")) {
                s.set(key, it)
            }
        }
        Options(tr("Cadran assombri"), s.value("dimFace", "Digital"), CADRANS) {
            s.set("dimFace", it)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConnectionSettings(s: DashboardStore, file: (String, String) -> Unit) {
    val location =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
            s.set("deviceWeather", ok)
        }
    Section {
        SettingsDisclosure("Weather") {
            DashToggle(tr("Utiliser la position approximative"), s.flag("deviceWeather")) { on ->
                if (on) location.launch(android.Manifest.permission.ACCESS_COARSE_LOCATION)
                else s.set("deviceWeather", false)
            }
            Field(s, "city", tr("Ville"))
            Options(tr("Température"), s.value("units", "°C"), listOf("°C", "°F")) {
                s.set("units", it)
            }
            Text(
                tr("Open-Meteo utilise le lieu choisi pour fournir la météo actuelle."),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        SettingsDisclosure("Home Assistant") {
            Field(s, "haBase", tr("Adresse HTTPS du serveur"))
            Field(s, "entity", tr("Identifiant de l’entité"), "light.living_room")
            var token by remember { mutableStateOf("") }
            OutlinedTextField(
                token,
                { token = it },
                singleLine = true,
                label = { Text(tr("Jeton d’accès")) },
                visualTransformation =
                    androidx.compose.ui.text.input.PasswordVisualTransformation(),
            )
            var choose by remember { mutableStateOf(false) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    {
                        Secrets.save(s.context, token)
                        token = ""
                    },
                    enabled = token.isNotBlank(),
                ) {
                    Text(tr("Enregistrer le jeton"))
                }
                TextButton(
                    {
                        Secrets.clear(s.context)
                        token = ""
                    },
                ) {
                    Text(tr("Oublier le jeton"))
                }
                TextButton({ choose = true }) { Text(tr("Parcourir les entités")) }
            }
            if (choose) {
                val entities by
                    reading(s.value("haBase") to s.value("credential")) { homeEntities(s) }
                var search by remember { mutableStateOf("") }
                AlertDialog(
                    onDismissRequest = { choose = false },
                    title = { Text(tr("Choisir une entité")) },
                    text = {
                        Column {
                            OutlinedTextField(
                                search,
                                { search = it },
                                label = { Text(tr("Rechercher une entité")) },
                                singleLine = true,
                            )
                            if (entities?.isSuccess != true)
                                Text(entities?.exceptionOrNull()?.message ?: tr("Chargement des entités…"))
                            LazyColumn(Modifier.heightIn(max = 300.dp)) {
                                items(
                                    entities?.getOrNull().orEmpty().filter {
                                        it.contains(search, true)
                                    },
                                ) { id ->
                                    TextButton(
                                        {
                                            s.set("entity", id)
                                            choose = false
                                        },
                                    ) {
                                        Text(id)
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton({ choose = false }) { Text(tr("Fermer")) } },
                )
            }
            Field(s, "service", tr("Action à l’appui (domaine.service)"), "homeassistant.toggle")
        }
        SettingsDisclosure(tr("JSON personnalisé")) {
            Field(s, "feed", tr("URL HTTPS du flux"))
            Field(s, "path", tr("Chemin de la valeur"), "status")
            Field(s, "feedLabel", tr("Libellé de la carte"), tr("État"))
        }
        SettingsDisclosure(tr("Anneaux d’utilisation Claude")) {
            DashToggle(tr("Dessiner des anneaux autour des caméras"), s.flag("lensRings")) {
                s.set("lensRings", it)
            }
            if (s.flag("lensRings")) {
                DashToggle(tr("Afficher les anneaux sur le fond"), s.flag("wallpaperRings", true)) {
                    s.set("wallpaperRings", it)
                }
                DashToggle(tr("Animer les compagnons"), s.flag("companionMotion", true)) {
                    s.set("companionMotion", it)
                }
                Field(s, "lensX", tr("Centre des caméras depuis la gauche (%)"), "16")
                Field(s, "lensY1", tr("Centre de la caméra du haut (%)"), "25")
                Field(s, "lensY2", tr("Centre de la caméra du bas (%)"), "75")
                Field(s, "lensRadius", tr("Rayon (% de la hauteur)"), "20")
            }
            Text(
                tr("Choisissez un fichier JSON de barre d’état ou un flux HTTPS pour chaque compte. L’écran arrière lit ses champs rate_limits."),
            )
            for (i in 1..2) {
                key(i) {
                    SettingsDisclosure(s.value("account$i", tr("Compte {0}", i))) {
                        Field(s, "account$i", tr("Nom du compte"), tr("Compte {0}", i))
                        Field(s, "usageUrl$i", tr("URL HTTPS du flux"))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextButton({ file("usageFile$i", "*/*") }) { Text(tr("Choisir un fichier JSON")) }
                            if (s.value("usageFile$i").isNotEmpty())
                                TextButton({ s.set("usageFile$i", "") }) { Text(tr("Retirer le fichier")) }
                        }
                        Options(
                            tr("Sonnerie"),
                            s.value("ring$i", "Session"),
                            listOf("Session", "Weekly", "Scoped weekly", "Battery", "Hidden"),
                        ) {
                            s.set("ring$i", it)
                        }
                        Options(
                            tr("Mesure"),
                            s.value("metric$i", "Usage"),
                            listOf("Usage", "Until reset")) {
                                s.set("metric$i", it)
                            }
                        colorSetting(s, "Ring $i", title = tr("Couleur de l’anneau"))
                        DashToggle(tr("Afficher le compagnon"), s.flag("companion$i", true)) {
                            s.set("companion$i", it)
                        }
                        if (s.flag("companion$i", true))
                            Options(
                                tr("Compagnon"),
                                s.value("mascot$i", if (i == 1) "Sprout" else "Firefly"),
                                companionStyles,
                            ) {
                                s.set("mascot$i", it)
                            }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProfileSettings(s: DashboardStore) {
    Section {
        for (name in listOf("Desk", "Headphones", "Night")) key(name) {
            SettingsDisclosure(name) {
                DashToggle(tr("Activer le profil"), s.flag("profile.$name")) { s.set("profile.$name", it) }
                val trigger =
                    when (name) {
                        "Desk" -> "Charging"
                        "Night" -> "Night hours"
                        else -> "Headphones"
                    }
                Options(
                    tr("Déclencheur"),
                    s.value("trigger.$name", trigger),
                    listOf("Charging", "Headphones", "Night hours", "Media playing", "Locked"),
                ) {
                    s.set("trigger.$name", it)
                }
                val available = s.pages().filter { it != Page.APPS }
                val destination =
                    available.find { it.name == s.value("page.$name") }?.title ?: "Wallpaper"
                Options(
                    tr("À l’activation"),
                    destination,
                    listOf("Wallpaper") + available.map { it.title }) {
                        s.set(
                            "page.$name",
                            available.find { page -> page.title == it }?.name.orEmpty())
                    }
                Options(
                    tr("Luminosité"),
                    s.value("brightness.$name", "System"),
                    listOf("System", "10%", "30%", "60%", "100%"),
                ) {
                    s.set("brightness.$name", it)
                }
                Options(
                    tr("Inactivité (secondes)"),
                    s.value("timeout.$name", "30"),
                    listOf("10", "30", "60", "120")) {
                        s.set("timeout.$name", it)
                    }
            }
        }
    }
}
