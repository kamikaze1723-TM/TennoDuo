package io.github.xiaomibutton.remapper

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.Build
import android.util.DisplayMetrics
import android.view.Display
import io.github.xiaomibutton.remapper.backscreen.core.BackScreen
import io.github.xiaomibutton.remapper.backscreen.core.RearCommands
import io.github.xiaomibutton.remapper.runtime.RuntimeStatus
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext

/** Un écran autre que le principal, que l’app ne reconnaît pas comme un écran arrière géré. */
internal data class EcranVu(val id: Int, val largeur: Int, val hauteur: Int, val nom: String)

/** Les marques dont les boutons ont une particularité à connaître. */
internal enum class Famille(val boutonEnPlus: Boolean = false) {
    XIAOMI,
    SAMSUNG,
    PIXEL,
    HONOR(true),
    NOTHING(true),
    ONEPLUS_OPPO(true),
    MOTOROLA(true),
    AUTRE;

    companion object {
        fun de(marque: String, fabricant: String): Famille {
            val noms = setOf(marque.trim().lowercase(Locale.ROOT), fabricant.trim().lowercase(Locale.ROOT))
            fun un(vararg n: String) = n.any { it in noms }
            return when {
                un("xiaomi", "redmi", "poco") -> XIAOMI
                un("samsung") -> SAMSUNG
                un("google") -> PIXEL
                un("honor") -> HONOR
                un("nothing", "cmf") -> NOTHING
                un("oneplus", "oppo", "realme") -> ONEPLUS_OPPO
                un("motorola") -> MOTOROLA
                else -> AUTRE
            }
        }
    }
}

/** Ce que le téléphone possède vraiment. Les écrans de l’app s’adaptent à ces valeurs. */
internal data class Telephone(
    val nom: String,
    val famille: Famille,
    val ecranArriere: Boolean,
    val boutonIa: Boolean,
    val autresEcrans: List<EcranVu>,
    val pliable: Boolean,
) {
    val boutonsSeuls: Boolean get() = !ecranArriere && !boutonIa

    companion object {
        /** La décision, sans rien lire du téléphone. */
        fun evaluer(
            marque: String,
            fabricant: String,
            modele: String,
            appareil: String,
            arriereTrouve: Boolean,
            toucheIaVue: Boolean,
            autresEcrans: List<EcranVu>,
            pliable: Boolean,
            toutAfficher: Boolean,
        ): Telephone {
            val m18 = xiaomi18ModelLabel(modele, appareil)
            val m17 = xiaomi17ModelLabel(modele, appareil)
            val arriere = arriereTrouve || m18 != null || m17 != null || toutAfficher
            return Telephone(
                nom = m18 ?: m17 ?: modele,
                famille = Famille.de(marque, fabricant),
                ecranArriere = arriere,
                // Les 17 Pro n’ont pas ce bouton, même si on demande de tout afficher.
                boutonIa = m17 == null && (m18 != null || toucheIaVue || toutAfficher),
                autresEcrans = if (arriere) emptyList() else autresEcrans,
                pliable = pliable,
            )
        }

        /** Vrai si `getevent -p` annonce le bouton IA (code 0x2b1) sur les boutons physiques du téléphone. */
        fun annonceIa(sortie: String): Boolean =
            sortie.split("add device").any { bloc ->
                "\"gpio-keys\"" in bloc && Regex("""(?:^|[\s:])02b1\b""", RegexOption.MULTILINE).containsMatchIn(bloc)
            }
    }
}

/** Lit le téléphone et garde le résultat pour tous les écrans de l’app. */
internal object Detection {
    private const val TOUT = "toutAfficher"
    private const val IA = "iaVue"

    /** Les écrans intégrés, même éteints ; une catégorie inconnue d’un ancien Android renvoie une liste vide. */
    private const val ECRANS_INTEGRES = "android.hardware.display.category.BUILT_IN_DISPLAYS"

    private val courant = MutableStateFlow<Telephone?>(null)
    val telephone: StateFlow<Telephone?> = courant

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences("telephone", Context.MODE_PRIVATE)

    fun lire(context: Context): Telephone = courant.value ?: actualiser(context)

    fun actualiser(context: Context): Telephone {
        val p = prefs(context)
        val arriere = if (Build.VERSION.SDK_INT >= 35) runCatching { BackScreen.findRearDisplay(context) }.getOrNull() else null
        return Telephone.evaluer(
            Build.BRAND.orEmpty(),
            Build.MANUFACTURER.orEmpty(),
            Build.MODEL.orEmpty(),
            Build.DEVICE.orEmpty(),
            arriere != null,
            p.getBoolean(IA, false),
            runCatching { autresEcrans(context) }.getOrDefault(emptyList()),
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE),
            p.getBoolean(TOUT, false),
        ).also { courant.value = it }
    }

    @Suppress("DEPRECATION")
    private fun autresEcrans(context: Context): List<EcranVu> {
        val dm = context.getSystemService(DisplayManager::class.java)
        val integres = runCatching { dm.getDisplays(ECRANS_INTEGRES).toList() }.getOrDefault(emptyList())
        // Sans la catégorie des écrans intégrés, un téléviseur ou un moniteur branché est écarté par son usage de présentation.
        val autres = dm.displays.filter { it.flags and Display.FLAG_PRESENTATION == 0 }
        return (integres + autres)
            .distinctBy { it.displayId }
            .filter { it.displayId != Display.DEFAULT_DISPLAY && it.flags and Display.FLAG_PRIVATE == 0 }
            .map { d ->
                val m = DisplayMetrics().also { d.getRealMetrics(it) }
                EcranVu(d.displayId, m.widthPixels, m.heightPixels, d.name.orEmpty())
            }
    }

    fun toutAfficher(context: Context) = prefs(context).getBoolean(TOUT, false)

    fun toutAfficher(context: Context, oui: Boolean) {
        prefs(context).edit().putBoolean(TOUT, oui).apply()
        actualiser(context)
    }

    /** Un modèle inconnu peut avoir le bouton IA : Shizuku permet de le voir sans dépendre d’une liste. */
    suspend fun chercherIa(context: Context) {
        if (lire(context).boutonIa || prefs(context).getBoolean(IA, false)) return
        if (xiaomi17ModelLabel(Build.MODEL, Build.DEVICE) != null) return
        val vue = withContext(Dispatchers.IO) {
            runCatching { Telephone.annonceIa(touchesAnnoncees()) }.getOrDefault(false)
        }
        if (vue) {
            prefs(context).edit().putBoolean(IA, true).apply()
            actualiser(context)
        }
    }

    fun touchesAnnoncees(): String = RearCommands.exec(4000) { RearCommands.processus("/system/bin/getevent", "-p") }.out

    fun reinitialiser(context: Context) {
        prefs(context).edit().clear().apply()
        actualiser(context)
    }

    /**
     * Un texte technique à coller dans un ticket. En anglais pour tout le monde, pour que les rapports se comparent.
     * Aucun numéro de série, compte ou identifiant personnel.
     */
    suspend fun rapport(context: Context, version: String?, status: RuntimeStatus, touches: List<String>): String {
        val t = actualiser(context)
        val entrees =
            if (!status.shizukuAuthorized) ""
            else withContext(Dispatchers.IO) { runCatching { resumeTouches(touchesAnnoncees()) }.getOrDefault("") }
        return buildString {
            appendLine("TennoDuo ${version.orEmpty()}")
            appendLine("phone: ${Build.MANUFACTURER} / ${Build.BRAND} / ${Build.MODEL} / ${Build.DEVICE}")
            appendLine("android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            appendLine("software: ${Build.DISPLAY}")
            appendLine("back screen: ${t.ecranArriere}, AI button: ${t.boutonIa}, foldable: ${t.pliable}")
            appendLine("other displays: " + t.autresEcrans.joinToString("; ") { "#${it.id} ${it.largeur}x${it.hauteur} ${it.nom}" }.ifEmpty { "none" })
            appendLine("shizuku: ${status.shizukuAuthorized}, accessibility: ${status.accessibilityConnected}")
            appendLine("tested keys: " + touches.joinToString("; ").ifEmpty { "none" })
            if (entrees.isNotEmpty()) append("input devices:\n$entrees")
        }.trim()
    }

    /** Le nom des périphériques d’entrée et, pour les boutons physiques seulement, les codes de leurs touches. */
    internal fun resumeTouches(sortie: String): String =
        sortie.split("add device").drop(1).mapNotNull { bloc ->
            val nom = Regex("""name:\s+"([^"]*)"""").find(bloc)?.groupValues?.get(1) ?: return@mapNotNull null
            val physique = Regex("gpio|key|pwr|pmic|button", RegexOption.IGNORE_CASE).containsMatchIn(nom)
            if (!physique) return@mapNotNull null
            val touches = bloc.substringAfter("(0001):", "").lines().let { l ->
                val fin = l.drop(1).indexOfFirst { "):" in it || "input props" in it }
                if (fin < 0) l else l.take(fin + 1)
            }
            val codes = touches.flatMap { Regex("""\b[0-9a-f]{4}\b""").findAll(it).map { c -> c.value }.toList() }
            "- $nom: " + codes.take(24).joinToString(" ") + if (codes.size > 24) " …" else ""
        }.joinToString("\n")
}
