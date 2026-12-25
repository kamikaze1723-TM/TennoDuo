package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.tr
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.documentfile.provider.DocumentFile
import java.io.BufferedInputStream
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream

/** Un fond HTML enregistré dans l’app : un dossier, et la page qu’il faut ouvrir dedans. */
internal data class FondHtml(val id: String, val nom: String, val dossier: File, val entree: String) {
    val page
        get() = File(dossier, entree)
}

/** Un réglage déclaré par la page avec `<meta name="ecran-option">`. */
internal data class OptionHtml(
    val cle: String,
    val type: String,
    val libelle: String,
    val defaut: String,
    val extras: List<String>,
)

/** Exemples livrés avec l’app, copiés dans la bibliothèque quand on les ajoute. */
internal enum class ModeleHtml(val fichier: String, private val nomFr: String, private val resumeFr: String) {
    AURORE("aurore.html", "Aurore", "Voiles lumineux et grande horloge"),
    ORBITE("orbite.html", "Orbite", "Anneaux qui suivent l’heure et la batterie"),
    TERMINAL("terminal.html", "Terminal", "Pluie de code et informations du téléphone"),
    PARTICULES("particules.html", "Particules", "Un réseau qui réagit au doigt"),
    SYNTHWAVE("synthwave.html", "Synthwave", "Soleil rétro et grille en mouvement"),
    VIERGE("vierge.html", "Page de départ", "Un modèle commenté pour créer le vôtre");

    val nom: String get() = tr(nomFr)
    val resume: String get() = tr(resumeFr)
}

internal object EtatHtml {
    /** Dernière erreur JavaScript de la page affichée, montrée dans les réglages. */
    var erreur by mutableStateOf<String?>(null)
}

/** La bibliothèque de fonds HTML, dans le stockage privé de l’app. */
internal object FondsHtml {
    private const val MAX_OCTETS = 200L * 1024 * 1024
    private const val MAX_FICHIERS = 2000
    const val MAX_EDITEUR = 400 * 1024L

    private fun racine(c: Context) = File(c.filesDir, "fonds_html").apply { mkdirs() }

    fun liste(c: Context): List<FondHtml> =
        racine(c)
            .listFiles { f -> f.isDirectory && !f.name.startsWith("tmp-") }
            .orEmpty()
            .mapNotNull { lire(it) }
            .sortedBy { it.nom.lowercase() }

    fun trouver(c: Context, id: String): FondHtml? =
        if (id.isBlank() || id.contains('/') || id.startsWith(".")) null
        else File(racine(c), id).takeIf { it.isDirectory }?.let { lire(it) }

    private fun lire(dossier: File): FondHtml? {
        val infos = File(dossier, INFOS).takeIf { it.isFile }?.readLines().orEmpty()
        val entree = infos.getOrNull(1) ?: return null
        if (!File(dossier, entree).isFile) return null
        return FondHtml(dossier.name, infos[0], dossier, entree)
    }

    private fun ecrireInfos(dossier: File, nom: String, entree: String) =
        File(dossier, INFOS).writeText(nom.replace('\n', ' ').trim().ifBlank { "Fond HTML" }.take(80) + "\n" + entree)

    fun renommer(fond: FondHtml, nom: String) = ecrireInfos(fond.dossier, nom, fond.entree)

    fun supprimer(fond: FondHtml) {
        fond.dossier.deleteRecursively()
    }

    fun ajouterModele(c: Context, modele: ModeleHtml): FondHtml =
        construire(c, modele.nom) { dossier ->
            c.assets.open("fonds_html/" + modele.fichier).use { copier(it, File(dossier, "index.html"), Compteur()) }
        }

    /** Un .zip, une page seule, ou une page choisie avec ses fichiers (styles, scripts, images…). */
    fun importer(c: Context, uris: List<Uri>): FondHtml {
        require(uris.isNotEmpty()) { tr("Aucun fichier choisi") }
        val noms = uris.map { nomDe(c, it) }
        val titre = noms.firstOrNull { estHtml(it) } ?: noms.first()
        return construire(c, titre.substringBeforeLast('.')) { dossier ->
            val compteur = Compteur()
            uris.zip(noms).forEach { (uri, nom) ->
                val flux = c.contentResolver.openInputStream(uri) ?: error(tr("Impossible d’ouvrir {0}", nom))
                BufferedInputStream(flux).use { entree ->
                    entree.mark(4)
                    val zip = entree.read() == 'P'.code && entree.read() == 'K'.code
                    entree.reset()
                    if (zip) dezipper(entree, dossier, compteur)
                    else copier(entree, sousDossier(dossier, nom.ifBlank { "index.html" }), compteur)
                }
            }
        }
    }

    fun importerDossier(c: Context, arbre: Uri): FondHtml {
        val source = DocumentFile.fromTreeUri(c, arbre) ?: error(tr("Impossible d’ouvrir ce dossier"))
        return construire(c, source.name ?: "Fond HTML") { dossier ->
            val compteur = Compteur()
            fun parcourir(d: DocumentFile, vers: File, niveau: Int) {
                require(niveau < 12) { tr("Trop de sous-dossiers") }
                for (f in d.listFiles()) {
                    val nom = f.name ?: continue
                    val cible = sousDossier(vers, nom)
                    if (f.isDirectory) parcourir(f, cible, niveau + 1)
                    else c.contentResolver.openInputStream(f.uri)?.use { copier(it, cible, compteur) }
                }
            }
            parcourir(source, dossier, 0)
        }
    }

    /** Prépare le fond à part, puis le met en place d’un coup : un import raté ne laisse rien. */
    private fun construire(c: Context, nom: String, remplir: (File) -> Unit): FondHtml {
        racine(c).listFiles { f -> f.name.startsWith("tmp-") }?.forEach { it.deleteRecursively() }
        val id = java.util.UUID.randomUUID().toString().take(13)
        val provisoire = File(racine(c), "tmp-$id").apply { mkdirs() }
        try {
            remplir(provisoire)
            val pages =
                provisoire
                    .walkTopDown()
                    .filter { it.isFile && estHtml(it.name) && !it.path.contains("__MACOSX") }
                    .map { it.relativeTo(provisoire).invariantSeparatorsPath }
                    .toList()
            val entree =
                pages.minWithOrNull(
                    compareBy({ it.count { x -> x == '/' } }, { !it.substringAfterLast('/').startsWith("index.") }, { it }))
                    ?: error(tr("Aucune page .html trouvée"))
            ecrireInfos(provisoire, nom, entree)
            val final = File(racine(c), id)
            check(provisoire.renameTo(final)) { tr("Impossible d’enregistrer ce fond") }
            return lire(final) ?: error(tr("Impossible de relire ce fond"))
        } catch (e: Exception) {
            provisoire.deleteRecursively()
            throw e
        }
    }

    private class Compteur(var octets: Long = 0, var fichiers: Int = 0)

    private fun copier(entree: InputStream, cible: File, compteur: Compteur) {
        require(++compteur.fichiers <= MAX_FICHIERS) { tr("Trop de fichiers (maximum {0})", MAX_FICHIERS) }
        cible.parentFile?.mkdirs()
        cible.outputStream().use { sortie ->
            val tampon = ByteArray(32 * 1024)
            while (true) {
                val n = entree.read(tampon)
                if (n < 0) break
                compteur.octets += n
                require(compteur.octets <= MAX_OCTETS) { tr("Ce fond dépasse 200 Mo") }
                sortie.write(tampon, 0, n)
            }
        }
    }

    private fun dezipper(entree: InputStream, dossier: File, compteur: Compteur) {
        ZipInputStream(entree).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (!e.isDirectory) copier(zip, sousDossier(dossier, e.name.replace('\\', '/')), compteur)
            }
        }
    }

    /** Le fichier [chemin] dans [dossier], en refusant tout chemin qui en sortirait. */
    fun sousDossier(dossier: File, chemin: String): File {
        val cible = File(dossier, chemin).canonicalFile
        require(cible.path.startsWith(dossier.canonicalPath + File.separator)) { tr("Chemin de fichier refusé") }
        require(cible.name != INFOS) { tr("Nom de fichier réservé") }
        return cible
    }

    private fun estHtml(nom: String) = nom.endsWith(".html", true) || nom.endsWith(".htm", true) || nom.endsWith(".xhtml", true)

    private fun nomDe(c: Context, uri: Uri): String =
        runCatching {
            c.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }
            .getOrNull()
            ?.substringAfterLast('/')
            .orEmpty()
            .ifBlank { "index.html" }

    fun code(fond: FondHtml): String = fond.page.readText()

    fun enregistrerCode(fond: FondHtml, texte: String) {
        val provisoire = File(fond.dossier, ".edition")
        provisoire.writeText(texte)
        check(provisoire.renameTo(fond.page)) { tr("Impossible d’enregistrer la page") }
    }

    fun options(fond: FondHtml): List<OptionHtml> =
        runCatching {
            fond.page.inputStream().use { flux ->
                val debut = ByteArray(256 * 1024)
                var n = 0
                while (n < debut.size) {
                    val lu = flux.read(debut, n, debut.size - n)
                    if (lu < 0) break
                    n += lu
                }
                lireOptions(String(debut, 0, n))
            }
        }
            .getOrDefault(emptyList())

    /** `<meta name="ecran-option" content="cle | type | Libellé | défaut | extra…">`, dans n’importe quel ordre d’attributs. */
    fun lireOptions(html: String): List<OptionHtml> =
        balise
            .findAll(html.replace(commentaire, ""))
            .mapNotNull { m ->
                val attributs = attribut.findAll(m.value).associate { it.groupValues[1].lowercase() to it.groupValues[3] }
                if (!attributs["name"].equals("ecran-option", true)) return@mapNotNull null
                val parts =
                    attributs["content"]
                        .orEmpty()
                        .replace("&quot;", "\"")
                        .replace("&#39;", "'")
                        .replace("&amp;", "&")
                        .split('|')
                        .map(String::trim)
                if (parts.size < 4 || !cleValide.matches(parts[0]) || parts[1] !in TYPES) return@mapNotNull null
                OptionHtml(parts[0], parts[1], parts[2], parts[3], parts.drop(4))
            }
            .distinctBy { it.cle }
            .take(40)
            .toList()

    private const val INFOS = ".fond"
    val TYPES = setOf("couleur", "curseur", "interrupteur", "texte", "choix")
    private val commentaire = Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
    private val balise = Regex("""<meta\b(?:"[^"]*"|'[^']*'|[^>"'])*>""", RegexOption.IGNORE_CASE)
    private val attribut = Regex("""([a-zA-Z-]+)\s*=\s*(["'])(.*?)\2""", RegexOption.DOT_MATCHES_ALL)
    private val cleValide = Regex("[A-Za-z][A-Za-z0-9_-]{0,39}")
}
