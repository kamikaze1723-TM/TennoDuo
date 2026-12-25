package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.tr
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.EditorPage
import io.github.xiaomibutton.remapper.PrimaryButton
import io.github.xiaomibutton.remapper.QuietText
import io.github.xiaomibutton.remapper.RemapperDialog
import io.github.xiaomibutton.remapper.ScreenGutter
import io.github.xiaomibutton.remapper.TileShape
import io.github.xiaomibutton.remapper.fr
import io.github.xiaomibutton.remapper.hexa
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReglagesFondHtml(s: DashboardStore) {
    val portee = rememberCoroutineScope()
    val id = s.value("htmlFond")
    val version = s.value("htmlVersion")
    val fonds by
        produceState<List<FondHtml>?>(null, version, id) {
            value = withContext(Dispatchers.IO) { FondsHtml.liste(s.context) }
        }
    val fond = fonds?.find { it.id == id }
    var message by remember { mutableStateOf("") }
    var occupe by remember { mutableStateOf(false) }
    var edition by remember { mutableStateOf<FondHtml?>(null) }
    var suppression by remember { mutableStateOf<FondHtml?>(null) }
    fun recharger() = s.set("htmlVersion", System.currentTimeMillis().toString())
    fun afficher(f: FondHtml) {
        s.set("htmlFond", f.id)
        recharger()
        applyToWallpaper(s.context, true)
    }
    fun ajouter(travail: () -> FondHtml) {
        if (occupe) return
        occupe = true
        message = ""
        portee.launch {
            message = resultMessage {
                val f = withContext(Dispatchers.IO) { travail() }
                afficher(f)
                tr("« {0} » ajouté", f.nom)
            }
            occupe = false
        }
    }
    val fichiers =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
            if (uris.isNotEmpty()) ajouter { FondsHtml.importer(s.context, uris) }
        }
    val dossier =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null) ajouter { FondsHtml.importerDossier(s.context, uri) }
        }
    Section("Page HTML") {
        if (occupe) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 9.dp))
        if (message.isNotEmpty()) QuietText(message, Modifier.padding(horizontal = 9.dp))
        fonds?.forEach { f ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                RadioButton(f.id == id, { afficher(f) })
                Text(f.nom, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton({ edition = f }) { Text(tr("Code")) }
                TextButton({ suppression = f }) { Text(tr("Supprimer")) }
            }
        }
        FlowRow(Modifier.padding(horizontal = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Button({ fichiers.launch(arrayOf("*/*")) }, enabled = !occupe) { Text(tr("Importer .html ou .zip")) }
            FilledTonalButton({ dossier.launch(null) }, enabled = !occupe) { Text(tr("Importer un dossier")) }
        }
        QuietText(
            tr("Pour une page avec des images, des styles ou des scripts à part, sélectionnez tous les fichiers ensemble, ou importez le .zip ou le dossier."),
            Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
        SettingsDisclosure(tr("Ajouter un exemple")) {
            ModeleHtml.entries.forEach { m ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(start = 5.dp)) {
                        Text(m.nom, style = MaterialTheme.typography.titleSmall)
                        QuietText(m.resume)
                    }
                    TextButton({ ajouter { FondsHtml.ajouterModele(s.context, m) } }, enabled = !occupe) { Text(tr("Ajouter")) }
                }
            }
        }
    }
    if (fond != null) {
        EtatHtml.erreur?.let { e ->
            Section(tr("Erreur dans la page")) {
                Text(e, Modifier.padding(9.dp), style = MaterialTheme.typography.bodySmall)
                TextButton({ recharger() }) { Text(tr("Recharger la page")) }
            }
        }
        val options = remember(fond, version) { FondsHtml.options(fond) }
        if (options.isNotEmpty())
            Section(tr("Réglages de « {0} »", fond.nom)) {
                options.forEach { o -> key(o.cle) { OptionDePage(s, "htmlOpt.$id.${o.cle}", o) } }
                TextButton({ options.forEach { s.remove("htmlOpt.$id.${it.cle}") } }) { Text(tr("Valeurs par défaut")) }
            }
        Section(tr("Affichage de la page")) {
            Options(
                tr("Échelle"),
                s.value("htmlEchelle", "Automatique"),
                listOf("Automatique", "Pixels réels", "50 %", "75 %", "125 %", "150 %", "200 %")) {
                    s.set("htmlEchelle", it)
                }
            Options(tr("Images par seconde"), s.value("htmlImages", "60"), listOf("15", "30", "60")) { s.set("htmlImages", it) }
            DashToggle(tr("Réagir au toucher"), s.flag("htmlTactile", true)) { s.set("htmlTactile", it) }
            DashToggle(tr("Fond transparent, sur la galerie"), s.flag("htmlTransparent")) { s.set("htmlTransparent", it) }
            DashToggle(tr("Son"), s.flag("htmlSon")) { s.set("htmlSon", it) }
            TextButton({ recharger() }) { Text(tr("Recharger la page")) }
        }
        Section(tr("Confidentialité")) {
            DashToggle(tr("Partager batterie, musique et météo avec la page"), s.flag("htmlDonnees", true)) {
                s.set("htmlDonnees", it)
            }
            DashToggle(tr("Autoriser Internet"), s.flag("htmlInternet.$id")) { s.set("htmlInternet.$id", it) }
            QuietText(
                tr("Par défaut, les connexions de la page sont bloquées. Si vous autorisez Internet, elle peut contacter n’importe quel site et lui transmettre les données partagées ci-dessus : ne le faites que pour une page de confiance. Ce choix ne vaut que pour cette page."),
                Modifier.padding(horizontal = 9.dp, vertical = 4.dp))
        }
    }
    edition?.let { f ->
        EditeurHtml(f, { edition = null }) { texte ->
            withContext(Dispatchers.IO) { FondsHtml.enregistrerCode(f, texte) }
            afficher(f)
        }
    }
    suppression?.let { f ->
        RemapperDialog(
            onDismissRequest = { suppression = null },
            title = { Text(tr("Supprimer « {0} » ?", f.nom)) },
            text = { Text(tr("La copie enregistrée dans l’app est supprimée. Votre fichier d’origine n’est pas touché.")) },
            confirmButton = {
                PrimaryButton(
                    tr("Supprimer"),
                    {
                        suppression = null
                        portee.launch {
                            withContext(Dispatchers.IO) { FondsHtml.supprimer(f) }
                            s.remove("htmlInternet.${f.id}")
                            s.prefs.all.keys.filter { it.startsWith("htmlOpt.${f.id}.") }.forEach(s::remove)
                            if (f.id == id) s.set("htmlFond", "")
                            recharger()
                        }
                    },
                    destructive = true)
            },
            dismissButton = { TextButton({ suppression = null }) { Text(tr("Annuler")) } },
        )
    }
}

@Composable
private fun OptionDePage(s: DashboardStore, cle: String, o: OptionHtml) {
    val valeur = s.value(cle, o.defaut)
    when (o.type) {
        "couleur" -> LigneCouleur(fr(o.libelle), couleurDe(valeur, couleurDe(o.defaut))) { s.set(cle, it.hexa().lowercase()) }
        "curseur" -> {
            val min = o.extras.getOrNull(0)?.toFloatOrNull() ?: 0f
            val max = (o.extras.getOrNull(1)?.toFloatOrNull() ?: 100f).coerceAtLeast(min + .001f)
            val fin = max - min <= 12f
            CurseurLibre(fr(o.libelle), valeur.toFloatOrNull() ?: min, min..max, entier = !fin) {
                s.set(cle, if (fin) String.format(java.util.Locale.ROOT, "%.2f", it) else "${it.toInt()}")
            }
        }
        "interrupteur" -> DashToggle(fr(o.libelle), valeur == "oui") { s.set(cle, if (it) "oui" else "non") }
        "choix" ->
            Options(fr(o.libelle), valeur, o.extras.joinToString(",").split(',').map(String::trim).filter(String::isNotEmpty)) {
                s.set(cle, it)
            }
        else ->
            OutlinedTextField(
                valeur,
                { s.set(cle, it.take(300)) },
                Modifier.fillMaxWidth(),
                label = { Text(fr(o.libelle)) },
                singleLine = true)
    }
}

@Composable
private fun EditeurHtml(fond: FondHtml, fermer: () -> Unit, enregistrer: suspend (String) -> Unit) {
    val portee = rememberCoroutineScope()
    var texte by remember(fond) { mutableStateOf<String?>(null) }
    var origine by remember(fond) { mutableStateOf("") }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(fond) {
        message = resultMessage {
            val lu =
                withContext(Dispatchers.IO) {
                    check(fond.page.length() <= FondsHtml.MAX_EDITEUR) {
                        tr("Cette page est trop longue pour l’éditeur. Modifiez-la ailleurs, puis importez-la à nouveau.")
                    }
                    FondsHtml.code(fond)
                }
            origine = lu
            texte = lu
            ""
        }
    }
    EditorPage(fond.nom, tr("CODE HTML"), atRoot = true, back = fermer) {
        Column(
            Modifier.fillMaxSize().imePadding().padding(horizontal = ScreenGutter),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (message.isNotEmpty()) QuietText(message)
                val code = texte
                if (code != null) {
                    OutlinedTextField(
                        code,
                        { texte = it },
                        Modifier.fillMaxWidth().weight(1f),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        shape = TileShape,
                        keyboardOptions =
                            KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false))
                    PrimaryButton(
                        if (code == origine) tr("Enregistré") else tr("Enregistrer et afficher"),
                        {
                            portee.launch {
                                message = resultMessage {
                                    enregistrer(code)
                                    origine = code
                                    tr("Page enregistrée et rechargée")
                                }
                            }
                        },
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        enabled = code != origine)
                }
            }
    }
}
