package io.github.xiaomibutton.remapper

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.app.LocaleManager
import android.content.Context
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import android.os.ParcelFileDescriptor
import android.util.AtomicFile
import java.io.File
import org.json.JSONArray
import org.json.JSONObject

/** Une langue ajoutée par l’utilisateur. */
internal class PackLangue(
    val code: String,
    val nom: String,
    val textes: Map<String, String>,
    val ecrans: Map<String, String>,
    val pluriels: Map<String, Map<String, String>>,
    val heures: List<String>,
    val minutes: List<String>,
    val heure: String,
) {
    val taille get() = textes.size + ecrans.size + pluriels.size

    fun json(): JSONObject =
        JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("code", code)
            .put("nom", nom)
            .put("textes", JSONObject(textes))
            .put("ecrans", JSONObject(ecrans))
            .put("pluriels", JSONObject().also { o -> pluriels.forEach { (k, v) -> o.put(k, JSONObject(v)) } })
            .put("heures", JSONArray(heures))
            .put("minutes", JSONArray(minutes))
            .put("heure", heure)

    /** L’heure en toutes lettres, si le fichier donne les 24 heures et les 60 minutes. */
    fun heureEnLettres(h: Int, m: Int): String? {
        if (heures.size != 24 || minutes.size != 60) return null
        return if (m == 0) heures[h] else heure.replace("{h}", heures[h]).replace("{m}", minutes[m])
    }

    companion object {
        const val FORMAT = "tenno-langue"
        const val CODE_MODELE = "xx"
    }
}

/** Les textes d’origine des écrans XML, livrés à part pour servir de référence et de modèle. */
internal class ReferenceEcrans(val ecrans: Map<String, String>, val pluriels: Map<String, Map<String, String>>) {
    companion object {
        val livree by lazy {
            val flux = checkNotNull(ReferenceEcrans::class.java.getResourceAsStream("/langues/ecrans.json"))
            lire(JSONObject(flux.bufferedReader(Charsets.UTF_8).use { it.readText() }))
        }

        fun lire(o: JSONObject) = ReferenceEcrans(textesDe(o.optJSONObject("ecrans")), plurielsDe(o.optJSONObject("pluriels")))

        fun textesDe(o: JSONObject?): Map<String, String> =
            buildMap { o?.keys()?.forEach { k -> (o.opt(k) as? String)?.let { put(k, it) } } }

        fun plurielsDe(o: JSONObject?): Map<String, Map<String, String>> =
            buildMap { o?.keys()?.forEach { k -> o.optJSONObject(k)?.let { put(k, textesDe(it)) } } }
    }
}

/** Les langues ajoutées depuis un fichier `.json`. Un fichier ne contient que du texte. */
internal object PacksLangue {
    const val MAX = 2 * 1024 * 1024
    private const val MAX_TEXTE = 4000
    private const val AIDE =
                "Set \"code\" (it, pl, pt-BR…) and \"nom\" (the language’s own name). Translate only the text on the right of each colon. Keep {0}, {1}, %1\$s, %d, %% and \\n. " +
                    "Optional: \"heures\" with 24 names for the hours and \"minutes\" with 60 names (index 0 to 59) for the clock in words."
    private val formeCode = Regex("[a-z]{2,3}(-[A-Z]{2})?")
    private val place = Regex("""\{\d\}""")
    private val argument = Regex("""%(?:\d\$)?[sd]|%%""")
    private val quantites = setOf("zero", "one", "two", "few", "many", "other")

    private var app: Application? = null
    private var chargeur: ResourcesLoader? = null
    private var fournisseur: ResourcesProvider? = null

    /** La langue dont les textes sont dans [chargeur], avec sa version. */
    private var affichee = ""

    class Resultat(val pack: PackLangue, val ignores: Int)

    /** Lit un fichier reçu. Un texte dont les valeurs ne correspondent pas ferait planter l’écran : il est écarté. */
    fun analyser(texte: String, connus: Set<String>, reference: ReferenceEcrans): Resultat {
        require(texte.length <= MAX) { tr("Ce fichier est trop gros pour une langue") }
        val o = runCatching { JSONObject(texte.removePrefix("\uFEFF")) }.getOrNull() ?: error(tr("Ce fichier n’est pas un JSON valide"))
        require(o.optString("format") == PackLangue.FORMAT) { tr("Ce fichier n’est pas une langue de l’app. Partez du modèle exporté.") }
        val code = o.optString("code").trim()
        require(code != PackLangue.CODE_MODELE) { tr("Remplacez « xx » par le code de votre langue, par exemple « it »") }
        require(formeCode.matches(code)) { tr("Code de langue invalide. Exemples : « it », « pl », « pt-BR ».") }
        val nom = o.optString("nom").trim().filterNot(Char::isISOControl).take(40)
        require(nom.isNotEmpty()) { tr("Donnez un nom à la langue dans « nom »") }
        var ignores = 0
        fun <T> garder(source: Map<String, T>, valable: (String, T) -> Boolean): Map<String, T> =
            source.filter { (k, v) -> valable(k, v).also { if (!it) ignores++ } }
        fun remplis(m: Map<String, String>) = m.filterValues { it.isNotBlank() }
        fun jetons(r: Regex, t: String) = r.findAll(t).map { it.value }.sorted().toList()
        fun memesArguments(origine: String, traduit: String): Boolean {
            val attendus = jetons(argument, origine)
            return traduit.length <= MAX_TEXTE &&
                (attendus.isEmpty() || (jetons(argument, traduit) == attendus && '%' !in argument.replace(traduit, "")))
        }
        val textes =
            garder(remplis(ReferenceEcrans.textesDe(o.optJSONObject("textes")))) { k, v ->
                k in connus && v.length <= MAX_TEXTE && jetons(place, k) == jetons(place, v)
            }
        val ecrans =
            garder(remplis(ReferenceEcrans.textesDe(o.optJSONObject("ecrans")))) { k, v ->
                reference.ecrans[k]?.let { memesArguments(it, v) } == true
            }
        val pluriels =
            garder(ReferenceEcrans.plurielsDe(o.optJSONObject("pluriels")).mapValues { remplis(it.value) }.filterValues { it.isNotEmpty() }) { k, formes ->
                val origine = reference.pluriels[k]?.get("other")
                origine != null && "other" in formes && formes.all { (q, t) ->
                    // « Une image ajoutée » peut se passer du nombre ; un repère inconnu, lui, ferait planter.
                    q in quantites && (memesArguments(origine, t) || (t.length <= MAX_TEXTE && '%' !in t))
                }
            }
        require(textes.isNotEmpty() || ecrans.isNotEmpty()) { tr("Aucun texte reconnu dans ce fichier") }
        fun liste(cle: String, nombre: Int): List<String> {
            val a = o.optJSONArray(cle) ?: return emptyList()
            return List(a.length()) { a.optString(it).trim().take(80) }.takeIf { it.size == nombre && it.all(String::isNotEmpty) }.orEmpty()
        }
        val heure = o.optString("heure").take(80).takeIf { "{h}" in it && "{m}" in it } ?: "{h} {m}"
        return Resultat(PackLangue(code, nom, textes, ecrans, pluriels, liste("heures", 24), liste("minutes", 60), heure), ignores)
    }

    /** Le nom de paquet des ressources, qui peut différer de l’identifiant de l’app. */
    private fun paquet(c: Context) = c.resources.getResourcePackageName(R.string.app_name)

    private fun dossier(c: Context) = File(c.filesDir, "langues")

    private fun fichier(c: Context, code: String) = File(dossier(c), "$code.json")

    private fun prefs(c: Context) = c.getSharedPreferences("langue", Context.MODE_PRIVATE)

    /** À appeler avant tout texte : enregistre les langues ajoutées et suit chaque écran qui s’ouvre. */
    fun preparer(application: Application) {
        app = application
        val packs =
            dossier(application).listFiles { f -> f.extension == "json" }.orEmpty().mapNotNull { f ->
                // Déjà vérifié à l’import ; relu avec les mêmes règles car les textes de l’app changent d’une version à l’autre.
                runCatching { analyser(f.readText(), Langue.table("en").keys, ReferenceEcrans.livree).pack }.getOrNull()
            }
        Langue.installer(packs)
        suivre()
        application.registerActivityLifecycleCallbacks(
            object : Application.ActivityLifecycleCallbacks {
                override fun onActivityPreCreated(activity: Activity, savedInstanceState: Bundle?) {
                    suivre()
                    chargeur?.let { c -> runCatching { activity.resources.addLoaders(c) } }
                }

                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

                override fun onActivityStarted(activity: Activity) = Unit

                override fun onActivityResumed(activity: Activity) = Unit

                override fun onActivityPaused(activity: Activity) = Unit

                override fun onActivityStopped(activity: Activity) = Unit

                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) = Unit
            })
    }

    /** Le choix fait dans l’app, ou null pour la langue du téléphone. */
    fun choix(c: Context): String? {
        if (Build.VERSION.SDK_INT < 33) return null
        val locales = c.getSystemService(LocaleManager::class.java).applicationLocales
        if (locales.isEmpty) return null
        val tag = locales[0].toLanguageTag()
        return prefs(c).getString("choix", null)?.takeIf { it == tag || java.util.Locale.forLanguageTag(it) == locales[0] }
            ?: Langue.correspondante(locales[0])
    }

    fun choisir(c: Context, code: String?) {
        if (Build.VERSION.SDK_INT < 33) return
        prefs(c).edit().putString("choix", code).commit()
        c.getSystemService(LocaleManager::class.java).applicationLocales =
            if (code == null) LocaleList.getEmptyLocaleList() else LocaleList.forLanguageTags(code)
        suivre()
    }

    fun ajouter(c: Context, texte: String): Resultat {
        val r = analyser(texte, Langue.table("en").keys, ReferenceEcrans.livree)
        dossier(c).mkdirs()
        val f = AtomicFile(fichier(c, r.pack.code))
        val flux = f.startWrite()
        try {
            flux.write(r.pack.json().toString().toByteArray(Charsets.UTF_8))
            f.finishWrite(flux)
        } catch (e: java.io.IOException) {
            f.failWrite(flux)
            throw e
        }
        return r
    }

    fun supprimer(c: Context, code: String) {
        AtomicFile(fichier(c, code)).delete()
        Langue.installer(Langue.packs.values.filter { it.code != code })
        if (choix(c) == code && code !in Langue.DISPONIBLES) choisir(c, null) else suivre()
    }

    /** Met les textes des écrans XML dans la langue du moment. En cas d’échec, ils restent dans leur langue d’origine. */
    @Synchronized
    fun suivre() {
        val c = app ?: return
        Langue.choisie = choix(c)
        val pack = Langue.packs[Langue.code]
        val cle = if (pack == null) "" else Langue.cle
        if (cle == affichee) return
        runCatching {
            val nouveau = if (pack == null) null else fournir(c, pack)
            val l = chargeur ?: ResourcesLoader().also { c.resources.addLoaders(it) }
            chargeur = l
            l.setProviders(listOfNotNull(nouveau))
            val ancien = fournisseur
            fournisseur = nouveau
            affichee = cle
            runCatching { ancien?.close() }
        }.onFailure { AppLog.add(LogArea.APP, "Language pack not applied to Android screens: ${it.javaClass.simpleName}") }
    }

    @SuppressLint("DiscouragedApi")
    private fun fournir(c: Context, pack: PackLangue): ResourcesProvider? {
        fun <T> identifies(m: Map<String, T>, type: String) =
            buildMap { m.forEach { (nom, v) -> c.resources.getIdentifier(nom, type, paquet(c)).let { if (it != 0) put(it, v) } } }
        val simples = identifies(pack.ecrans, "string")
        val pluriels = identifies(pack.pluriels, "plurals")
        if (simples.isEmpty() && pluriels.isEmpty()) return null
        val table = TableRessources.fabriquer(paquet(c), simples, pluriels, listOf("") + Langue.DISPONIBLES.keys)
        val f = File.createTempFile("langue", ".arsc", c.cacheDir)
        try {
            f.writeBytes(table)
            return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY).use { ResourcesProvider.loadFromTable(it, null) }
        } finally {
            f.delete()
        }
    }

    /** Le fichier à traduire : la clé est le texte français, la valeur celui à remplacer. */
    @SuppressLint("DiscouragedApi")
    fun modele(c: Context): JSONObject {
        val reference = ReferenceEcrans.livree
        val code = Langue.code
        val pack = Langue.packs[code]
        val textes = Langue.table("en").keys.associateWith { t -> if (code == Langue.FRANCAIS && pack == null) Langue.avec("en") { tr(t) } else tr(t) }
        val ecrans =
            reference.ecrans.mapValues { (nom, anglais) ->
                val id = if (code in setOf("en", Langue.FRANCAIS) && pack == null) 0 else c.resources.getIdentifier(nom, "string", paquet(c))
                pack?.ecrans?.get(nom) ?: if (id != 0) c.getString(id) else anglais
            }
        val pluriels = reference.pluriels.mapValues { (nom, formes) -> pack?.pluriels?.get(nom) ?: formes }
        val contenu =
            PackLangue(
                    pack?.code ?: PackLangue.CODE_MODELE, pack?.nom ?: "", textes, ecrans, pluriels, pack?.heures.orEmpty(),
                    pack?.minutes.orEmpty(), pack?.heure ?: "{h} {m}")
                .json()
        // Le mode d’emploi d’abord, pour qu’on le voie en ouvrant le fichier.
        val fichier = JSONObject().put("aide", AIDE)
        contenu.keys().forEach { fichier.put(it, contenu.get(it)) }
        return fichier
    }
}
