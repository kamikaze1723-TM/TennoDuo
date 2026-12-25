package io.github.xiaomibutton.remapper

import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.reflect.KProperty

/**
 * Les textes sont écrits en français dans le code et traduits à l’affichage par [tr].
 *
 * Chaque langue est un fichier `resources/langues/<code>.txt` : une ligne par texte, le français, une
 * tabulation, la traduction. Un texte absent s’affiche en anglais, puis en français. Les écrans XML
 * ont leurs propres traductions dans `res/values-<code>`. L’utilisateur peut aussi ajouter une langue
 * depuis un fichier `.json` : voir [PacksLangue].
 */
internal object Langue {
    const val FRANCAIS = "fr"
    private const val REPLI = "en"

    /** Le nom de chaque langue dans cette langue, pour s’y retrouver depuis n’importe laquelle. */
    val DISPONIBLES = linkedMapOf(FRANCAIS to "Français", "en" to "English", "es" to "Español", "de" to "Deutsch")

    private val forcee = ThreadLocal<String?>()
    private val tables = ConcurrentHashMap<String, Map<String, String>>()

    /** Les langues ajoutées. Une langue ajoutée peut aussi corriger une langue livrée. */
    @Volatile
    var packs: Map<String, PackLangue> = emptyMap()
        private set

    @Volatile private var version = 0

    /** Le choix fait dans l’app ; Android peut lui préférer une langue qu’il connaît mieux. */
    @Volatile var choisie: String? = null

    val codes: Set<String>
        get() = DISPONIBLES.keys + packs.keys

    fun nom(code: String): String = packs[code]?.nom ?: DISPONIBLES[code] ?: code

    fun installer(nouveaux: Collection<PackLangue>) {
        packs = nouveaux.associateBy { it.code }
        version++
    }

    fun correspondante(locale: Locale): String? {
        val connus = codes
        return locale.toLanguageTag().takeIf { it in connus }
            ?: connus.find { '-' !in it && Locale.forLanguageTag(it).language == locale.language }
    }

    /** Android règle la langue par défaut du processus, choix fait dans l’app compris. */
    val code: String
        get() = forcee.get() ?: choisie?.takeIf { it in codes } ?: correspondante(Locale.getDefault()) ?: REPLI

    /** Change aussi quand une langue ajoutée est remplacée par une version plus récente. */
    val cle: String
        get() = "$code#$version"

    fun <T> avec(code: String, bloc: () -> T): T {
        val avant = forcee.get()
        forcee.set(code)
        try {
            return bloc()
        } finally {
            forcee.set(avant)
        }
    }

    fun table(code: String): Map<String, String> =
        tables.getOrPut(code) {
            val flux = Langue::class.java.getResourceAsStream("/langues/$code.txt") ?: return@getOrPut emptyMap()
            flux.bufferedReader(Charsets.UTF_8).use { lecteur -> lire(lecteur.readText()) }
        }

    fun lire(texte: String): Map<String, String> =
        texte.split('\n')
            .filter { '\t' in it && !it.startsWith("#") }
            .associate { ligne ->
                ligne.substringBefore('\t').replace("\\n", "\n") to
                    ligne.substringAfter('\t').trimEnd('\r').replace("\\n", "\n")
            }

    fun traduire(texte: String): String {
        val langue = code
        packs[langue]?.textes?.get(texte)?.let { return it }
        if (langue == FRANCAIS) return texte
        return table(langue)[texte] ?: table(REPLI)[texte] ?: texte
    }
}

private val place = Regex("""\{(\d)\}""")

/** Traduit [texte] ; `{0}`, `{1}`… reçoivent [valeurs], dans l’ordre que demande chaque langue. */
internal fun tr(texte: String, vararg valeurs: Any?): String {
    val traduit = Langue.traduire(texte)
    if (valeurs.isEmpty()) return traduit
    return place.replace(traduit) { m -> valeurs.getOrNull(m.groupValues[1].toInt()).toString() }
}

/** Une liste de textes construite une fois par langue, pour suivre un changement sans redémarrer. */
internal class ParLangue<T : Any>(private val construire: () -> T) {
    private val valeurs = ConcurrentHashMap<String, T>()

    operator fun getValue(objet: Any?, propriete: KProperty<*>): T {
        val cle = Langue.cle
        return valeurs[cle] ?: construire().also { valeurs[cle] = it }
    }
}

internal fun String.minuscule() = replaceFirstChar { it.lowercase() }

internal fun String.majuscule() = replaceFirstChar { it.uppercase() }
