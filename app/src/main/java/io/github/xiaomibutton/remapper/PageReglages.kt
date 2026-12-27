package io.github.xiaomibutton.remapper

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.runtime.RuntimeStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class Rubrique(private val titreFr: String, private val resumeFr: String, val icone: Int) {
    TELEPHONE("Mon téléphone", "Ce qu’il permet, test des touches et rapport à copier", R.drawable.action_smartphone),
    ACCES("Accès avancé", "Avec Shizuku, ou par TennoDuo lui-même", R.drawable.action_lock),
    APPARENCE("Apparence", "Couleur, mode sombre, arrondis, taille du texte", R.drawable.action_brightness_auto),
    LANGUE("Langue", "Choisir une langue ou en ajouter une", R.drawable.action_message),
    GESTES("Bouton IA", "Délais, conditions et profils par app", R.drawable.action_touch_app),
    DEMARRAGE("Démarrage", "Reprendre les fonctions après un redémarrage", R.drawable.action_replay),
    AUTORISATIONS("Autorisations", "Accessibilité, notifications, Ne pas déranger", R.drawable.action_notifications),
    SAUVEGARDE("Sauvegarde", "Exporter, importer ou réinitialiser", R.drawable.action_content_paste),
    DIAGNOSTIC("Diagnostic", "État des boutons, de l’écran arrière et journal", R.drawable.action_info);

    val titre: String get() = tr(titreFr)
    val resume: String get() = tr(resumeFr)
}

@Composable
internal fun PageReglages(
    config: AppConfig,
    status: RuntimeStatus,
    avecIa: Boolean,
    ouverte: Rubrique?,
    ouvrir: (Rubrique?) -> Unit,
    version: String?,
    change: ((AppConfig) -> AppConfig) -> Unit,
    launchSystem: (Intent) -> Unit,
    exporter: () -> Unit,
    importer: () -> Unit,
    retablirXiaomi: () -> Unit,
    demarrage: Boolean,
    reglerDemarrage: (Boolean) -> Unit,
    reinitialiser: () -> Unit,
) {
    if (ouverte == null) {
        Headline(tr("Réglages"))
        Panel {
            Rubrique.entries.filter { avecIa || it != Rubrique.GESTES }.forEachIndexed { i, r ->
                if (i > 0) RowDivider(start = 68)
                SettingRow(r.titre, r.resume, { ouvrir(r) }, icon = r.icone)
            }
        }
        QuietText(tr("TennoDuo {0} · par TennoCore, d’après Xiaomi Action Remapper de nezorflame · GPLv3", version.orEmpty()), Modifier.padding(horizontal = 4.dp))
        return
    }
    BackHandler { ouvrir(null) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            onClick = { ouvrir(null) },
            modifier = Modifier.size(46.dp).semantics { contentDescription = tr("Retour aux réglages") },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer) {
                Box(contentAlignment = Alignment.Center) { LineIcon(Mark.BACK, Modifier.size(20.dp)) }
            }
        Headline(ouverte.titre)
    }
    when (ouverte) {
        Rubrique.TELEPHONE -> PageTelephone(status, version)
        Rubrique.ACCES -> PageAcces(status, launchSystem)
        Rubrique.APPARENCE -> ReglagesApparence()
        Rubrique.LANGUE -> ReglagesLangue()
        Rubrique.GESTES -> {
            ReglagesDelais(config, change)
            MappingOptions(config, change)
        }
        Rubrique.DEMARRAGE -> StartupPreference(demarrage, reglerDemarrage)
        Rubrique.AUTORISATIONS -> ReglagesAutorisations(status, launchSystem)
        Rubrique.SAUVEGARDE ->
            Panel {
                if (avecIa) {
                    SettingRow(tr("Exporter le bouton IA"), tr("Enregistre ses gestes et ses délais dans un fichier JSON"), exporter,
                        icon = R.drawable.action_open_in_new)
                    RowDivider(start = 68)
                    SettingRow(tr("Importer le bouton IA"), tr("Vérifier une configuration enregistrée"), importer,
                        icon = R.drawable.action_content_paste)
                    RowDivider(start = 68)
                    SettingRow(tr("Rétablir le comportement de Xiaomi"), tr("Libère le bouton IA et conserve vos actions"), retablirXiaomi,
                        icon = R.drawable.action_replay)
                    RowDivider(start = 68)
                }
                SettingRow(tr("Tout réinitialiser"), tr("Boutons, app et écran arrière"), reinitialiser, icon = R.drawable.action_clear_all)
            }
        Rubrique.DIAGNOSTIC -> Diagnostics(status, launchSystem, showsButton = avecIa)
    }
}

/** Android garde ce choix lui-même : il vaut pour toute l’app, écran arrière compris. */
@Composable
private fun ReglagesLangue() {
    val context = LocalContext.current
    if (Build.VERSION.SDK_INT < 33) {
        QuietText(tr("L’app suit la langue du téléphone. En choisir une autre nécessite Android 13 ou plus récent."))
        return
    }
    val portee = rememberCoroutineScope()
    var choix by remember { mutableStateOf(PacksLangue.choix(context)) }
    var packs by remember { mutableStateOf(Langue.packs) }
    var message by rememberSaveable { mutableStateOf("") }
    var occupe by remember { mutableStateOf(false) }
    var suppression by remember { mutableStateOf<String?>(null) }
    fun choisir(code: String?) {
        choix = code
        PacksLangue.choisir(context, code)
    }
    fun travailler(travail: suspend () -> String) {
        if (occupe) return
        occupe = true
        portee.launch {
            message =
                try {
                    travail()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    e.localizedMessage ?: e.javaClass.simpleName
                }
            occupe = false
        }
    }
    val importer =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                travailler {
                    val r =
                        withContext(Dispatchers.IO) {
                            val flux = context.contentResolver.openInputStream(uri) ?: error(tr("Impossible d’ouvrir ce fichier"))
                            val octets = flux.use { lireAuPlus(it, PacksLangue.MAX) }
                            PacksLangue.ajouter(context, octets.toString(Charsets.UTF_8))
                        }
                    Langue.installer(Langue.packs.values.filter { it.code != r.pack.code } + r.pack)
                    packs = Langue.packs
                    val deja = choix == r.pack.code
                    choisir(r.pack.code)
                    // Android ne recrée pas l’écran si la langue choisie reste la même.
                    if (deja) (context as? Activity)?.recreate()
                    val total = Langue.table("en").size + ReferenceEcrans.livree.run { ecrans.size + pluriels.size }
                    tr("« {0} » ajouté : {1} textes sur {2}.", r.pack.nom, r.pack.taille, total) +
                        if (r.ignores > 0) " " + tr("{0} textes ignorés : inconnus, ou leurs repères comme {1} ont changé.", r.ignores, "{0}, %s") else ""
                }
        }
    val exporter =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            if (uri != null)
                travailler {
                    withContext(Dispatchers.IO) {
                        val texte = PacksLangue.modele(context).toString(2)
                        (context.contentResolver.openOutputStream(uri, "wt") ?: error(tr("Impossible d’écrire ce fichier")))
                            .bufferedWriter()
                            .use { it.write(texte) }
                    }
                    tr("Modèle exporté")
                }
        }
    @Composable
    fun ligne(code: String?, nom: String, ajoutee: Boolean) {
        Row(
            Modifier.fillMaxWidth()
                .selectable(choix == code, role = Role.RadioButton) { choisir(code) }
                .heightIn(min = 54.dp)
                .padding(start = 16.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
                Text(nom, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                if (ajoutee) TextButton({ suppression = code }) { Text(tr("Supprimer")) }
                RadioButton(choix == code, onClick = null)
            }
    }
    Panel {
        ligne(null, tr("Langue du téléphone"), false)
        (Langue.DISPONIBLES.keys + packs.keys).forEach { code ->
            RowDivider()
            ligne(code, packs[code]?.nom ?: Langue.DISPONIBLES[code].orEmpty(), code in packs)
        }
    }
    if (message.isNotEmpty()) QuietText(message, Modifier.padding(horizontal = 4.dp))
    GroupTitle(tr("Ajouter une langue"))
    Panel {
        SettingRow(
            tr("Exporter le modèle"), tr("Un fichier .json avec tous les textes, à traduire"),
            {
                try {
                    val pack = Langue.packs[Langue.code]
                    exporter.launch("langue-${pack?.code ?: PackLangue.CODE_MODELE}.json")
                } catch (_: ActivityNotFoundException) {
                    message = tr("Le sélecteur de documents d’Android est indisponible sur cet appareil")
                }
            },
            enabled = !occupe,
            icon = R.drawable.action_open_in_new)
        RowDivider(start = 68)
        SettingRow(
            tr("Importer une langue"), tr("Choisir un fichier .json traduit"),
            {
                try {
                    importer.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                } catch (_: ActivityNotFoundException) {
                    message = tr("Le sélecteur de documents d’Android est indisponible sur cet appareil")
                }
            },
            enabled = !occupe,
            icon = R.drawable.action_content_paste)
    }
    QuietText(
        tr("Dans le fichier, remplacez le code et le nom de la langue, puis traduisez seulement le texte à droite de chaque « : ». Un texte manquant s’affiche en anglais. Avec le code d’une langue déjà présente, comme « es », le fichier corrige ses textes."),
        Modifier.padding(horizontal = 4.dp))
    suppression?.let { code ->
        RemapperDialog(
            onDismissRequest = { suppression = null },
            title = { Text(tr("Supprimer « {0} » ?", Langue.nom(code))) },
            text = { Text(tr("Le fichier d’origine n’est pas touché. Vous pourrez l’importer à nouveau.")) },
            confirmButton = {
                PrimaryButton(
                    tr("Supprimer"),
                    onClick = {
                        suppression = null
                        message = ""
                        val active = Langue.code == code
                        PacksLangue.supprimer(context, code)
                        packs = Langue.packs
                        choix = PacksLangue.choix(context)
                        if (active) (context as? Activity)?.recreate()
                    },
                    destructive = true)
            },
            dismissButton = { TextButton({ suppression = null }) { Text(tr("Annuler")) } })
    }
    QuietText(
        tr("Une langue du téléphone absente de cette liste s’affiche en anglais. Quelques messages techniques restent en anglais."),
        Modifier.padding(horizontal = 4.dp))
}

private fun lireAuPlus(flux: java.io.InputStream, max: Int): ByteArray {
    val sortie = java.io.ByteArrayOutputStream()
    val tampon = ByteArray(16 * 1024)
    while (true) {
        val lu = flux.read(tampon)
        if (lu < 0) return sortie.toByteArray()
        require(sortie.size() + lu <= max) { tr("Ce fichier est trop gros pour une langue") }
        sortie.write(tampon, 0, lu)
    }
}
