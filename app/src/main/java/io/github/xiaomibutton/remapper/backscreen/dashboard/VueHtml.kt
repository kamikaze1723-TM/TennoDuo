package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.tr
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color as CouleurAndroid
import android.graphics.Insets
import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.net.Uri
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import io.github.xiaomibutton.remapper.backscreen.battery.ChargingStatus
import io.github.xiaomibutton.remapper.backscreen.core.BackScreen
import java.io.ByteArrayInputStream
import java.io.FilterInputStream
import java.io.InputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import org.json.JSONObject

internal const val SCENE_HTML = "Page HTML"

/** Domaine réservé (RFC 2606) : il n’existe pas sur Internet, donc aucune page ne peut s’y substituer. */
private const val HOTE = "fond.invalid"

/** Ce que l’app prépare avant de lancer la page. Un changement recharge la page. */
private data class ReglagesHtml(
    val internet: Boolean,
    val son: Boolean,
    val images: Int,
    val transparent: Boolean,
)

/** Le fond HTML choisi, avec son état mis à jour en direct (heure, batterie, musique, options). */
@Composable
internal fun FondHtmlAffiche(s: DashboardStore, lit: Boolean, locked: Boolean, tilt: Float) {
    val id = s.value("htmlFond")
    val version = s.value("htmlVersion")
    val fond = remember(id, version) { FondsHtml.trouver(s.context, id) }
    if (fond == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(tr("Choisissez une page HTML"), color = Color.White)
        }
        return
    }
    val options = remember(fond, version) { FondsHtml.options(fond) }
    val partage = s.flag("htmlDonnees", true)
    val lecteur = if (partage) player(s) else null
    val telephone by
        produceState(JSONObject(), lit, locked, partage, lecteur) {
            while (partage) {
                value = donneesTelephone(s.context, lecteur, locked)
                if (!lit) break
                delay(2000)
            }
        }
    val meteo by
        reading(if (partage) s.value("city") to s.flag("deviceWeather") else null, 900000) {
            if (partage) weather(s).label else ""
        }
    val arriere = remember { BackScreen.findRearDisplay(s.context) }
    val densiteArriere =
        remember(arriere) {
            arriere?.let { s.context.createDisplayContext(it).resources.displayMetrics.density } ?: 2.75f
        }
    val marges = remember(arriere) { arriere?.let(BackScreen::naturalCameraInsets) ?: Insets.NONE }
    val zoom =
        when (val choix = s.value("htmlEchelle", "Automatique")) {
            "Automatique" -> 1f
            "Pixels réels" -> 1f / densiteArriere
            else -> (choix.removeSuffix(" %").toFloatOrNull() ?: 100f) / 100f
        }
    val etat =
        JSONObject().apply {
            val valeurs = JSONObject()
            options.forEach { valeurs.put(it.cle, valeurOption(it, s.value("htmlOpt.$id.${it.cle}", it.defaut))) }
            put("options", valeurs)
            telephone.keys().forEach { put(it, telephone.get(it)) }
            put("meteo", meteo?.getOrNull()?.takeIf(String::isNotBlank) ?: JSONObject.NULL)
            put("allume", lit)
            put("verrouille", locked)
            put("inclinaison", (tilt * 20).roundToInt() / 20.0)
            put("filtre", Filtres.css(s))
            fun marge(px: Int) = (px / (densiteArriere * zoom)).roundToInt()
            put(
                "marges",
                JSONObject()
                    .put("gauche", marge(marges.left))
                    .put("haut", marge(marges.top))
                    .put("droite", marge(marges.right))
                    .put("bas", marge(marges.bottom)),
            )
        }
    val reglages =
        ReglagesHtml(
            s.flag("htmlInternet.$id"),
            s.flag("htmlSon"),
            s.value("htmlImages", "60").toIntOrNull() ?: 60,
            s.flag("htmlTransparent"),
        )
    val densite = LocalDensity.current.density
    val tactile = s.flag("htmlTactile", true)
    key(id, version, reglages) {
        AndroidView(
            factory = { VueHtml(it, fond, reglages, etat.toString()) },
            modifier = Modifier.fillMaxSize(),
            update = {
                it.regler(densite * zoom / it.resources.displayMetrics.density, tactile)
                it.actualiser(etat.toString())
                it.animer(lit)
            },
            onRelease = VueHtml::liberer,
        )
    }
}

private fun donneesTelephone(c: Context, lecteur: android.media.session.MediaController?, verrouille: Boolean): JSONObject {
    val meta = lecteur?.metadata
    return JSONObject().apply {
        put("batterie", JSONObject().put("niveau", battery(c)).put("charge", ChargingStatus.isPlugged(c)))
        put(
            "musique",
            // Comme les panneaux, la page ne reçoit pas les titres quand le téléphone est verrouillé.
            if (verrouille || meta == null) JSONObject.NULL
            else
                JSONObject()
                    .put("titre", meta.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty())
                    .put("artiste", meta.getString(MediaMetadata.METADATA_KEY_ARTIST).orEmpty())
                    .put("lecture", lecteur.playbackState?.state == PlaybackState.STATE_PLAYING),
        )
    }
}

private fun valeurOption(option: OptionHtml, valeur: String): Any =
    when (option.type) {
        "interrupteur" -> valeur == "oui"
        "curseur" -> valeur.toDoubleOrNull()?.takeIf(Double::isFinite) ?: 0.0
        else -> valeur
    }

/**
 * La page, à l’échelle de l’écran arrière. Elle est servie depuis le stockage privé de l’app sur un
 * domaine fictif : pas d’accès aux fichiers du téléphone, aux autorisations ni, sauf choix contraire,
 * à Internet. La page reçoit des données de l’app, mais ne peut rien lui commander.
 */
@SuppressLint("ViewConstructor", "SetJavaScriptEnabled")
private class VueHtml(
    context: Context,
    private val fond: FondHtml,
    private val reglages: ReglagesHtml,
    etatInitial: String,
) : FrameLayout(context) {
    private var web: WebView? = null
    private var facteur = 1f
    private var tactile = true
    private var animee: Boolean? = null
    private var prete = false
    private var libere = false
    private var essais = 0
    private var envoye = ""

    @Volatile private var etat = etatInitial

    init {
        creer()
    }

    private fun creer() {
        if (libere) return
        prete = false
        envoye = ""
        animee = null
        val vue = runCatching { WebView(context) }.getOrElse {
            EtatHtml.erreur = tr("Le moteur web d’Android (WebView) est indisponible.")
            return
        }
        web = vue
        vue.setBackgroundColor(if (reglages.transparent) CouleurAndroid.TRANSPARENT else CouleurAndroid.BLACK)
        vue.isVerticalScrollBarEnabled = false
        vue.isHorizontalScrollBarEnabled = false
        vue.overScrollMode = View.OVER_SCROLL_NEVER
        vue.isLongClickable = false
        vue.setOnLongClickListener { true }
        vue.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            allowFileAccess = false
            allowContentAccess = false
            javaScriptCanOpenWindowsAutomatically = false
            setSupportMultipleWindows(false)
            setSupportZoom(false)
            setGeolocationEnabled(false)
            textZoom = 100
            cacheMode = WebSettings.LOAD_NO_CACHE
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        }
        vue.webChromeClient = Interface()
        vue.webViewClient = Client()
        addView(vue, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        EtatHtml.erreur = null
        vue.loadUrl("https://$HOTE/" + Uri.encode(fond.entree, "/"))
    }

    fun regler(facteur: Float, tactile: Boolean) {
        this.tactile = tactile
        if (!facteur.isFinite() || facteur <= 0f || facteur == this.facteur) return
        this.facteur = facteur
        requestLayout()
    }

    fun actualiser(nouvel: String) {
        etat = nouvel
        if (!prete || nouvel == envoye) return
        envoye = nouvel
        web?.evaluateJavascript("window.__ecranMaj&&window.__ecranMaj(" + sur(nouvel) + ")", null)
    }

    /** Assombri ou caché : la dernière image reste affichée et les animations s’arrêtent. */
    fun animer(oui: Boolean) {
        if (animee == oui) return
        animee = oui
        if (oui) web?.onResume() else web?.onPause()
    }

    fun liberer() {
        libere = true
        web?.let {
            removeView(it)
            it.stopLoading()
            it.destroy()
        }
        web = null
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val l = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(l, h)
        web?.measure(
            MeasureSpec.makeMeasureSpec((l / facteur).roundToInt().coerceAtLeast(1), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec((h / facteur).roundToInt().coerceAtLeast(1), MeasureSpec.EXACTLY),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        web?.apply {
            layout(0, 0, measuredWidth, measuredHeight)
            pivotX = 0f
            pivotY = 0f
            scaleX = facteur
            scaleY = facteur
        }
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean = tactile && super.dispatchTouchEvent(ev)

    private inner class Interface : WebChromeClient() {
        override fun onConsoleMessage(m: ConsoleMessage): Boolean {
            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR)
                EtatHtml.erreur = m.message().take(300) + tr(" (ligne {0})", m.lineNumber())
            return true
        }

        // Une boîte de dialogue bloquerait l’écran arrière.
        override fun onJsAlert(v: WebView?, url: String?, message: String?, r: JsResult): Boolean {
            r.cancel()
            return true
        }

        override fun onJsConfirm(v: WebView?, url: String?, message: String?, r: JsResult): Boolean {
            r.cancel()
            return true
        }

        override fun onJsPrompt(v: WebView?, url: String?, message: String?, defaut: String?, r: JsPromptResult): Boolean {
            r.cancel()
            return true
        }
    }

    private inner class Client : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = request.url.host != HOTE

        override fun onPageFinished(view: WebView, url: String?) {
            prete = true
            actualiser(etat)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail?): Boolean {
            // Sans cette réponse, Android fermerait toute l’app avec la page.
            removeView(view)
            view.destroy()
            if (web === view) web = null
            EtatHtml.erreur = tr("La page s’est arrêtée. Elle utilise peut-être trop de mémoire.")
            if (++essais <= 2) postDelayed({ creer() }, 3000)
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val url = request.url
            if (url.scheme == "data" || url.scheme == "blob") return null
            if (url.host != HOTE) return if (reglages.internet && url.scheme == "https") null else refus(403, tr("Internet désactivé"))
            return try {
                servir(url.path.orEmpty().trimStart('/').ifEmpty { fond.entree }, request)
            } catch (_: Exception) {
                refus(404, tr("Introuvable"))
            }
        }
    }

    private fun refus(code: Int, raison: String) =
        WebResourceResponse(
            "text/plain",
            "utf-8",
            code,
            if (code == 404) "Not Found" else "Forbidden",
            emptyMap(),
            ByteArrayInputStream(raison.toByteArray()),
        )

    private fun servir(chemin: String, request: WebResourceRequest): WebResourceResponse {
        val fichier = FondsHtml.sousDossier(fond.dossier, chemin)
        if (!fichier.isFile) return refus(404, tr("Introuvable"))
        val type = typeMime(fichier.extension.lowercase())
        val entetes = HashMap<String, String>()
        entetes["Cache-Control"] = "no-store"
        // Bloque aussi ce qui ne passe pas par cette fonction, comme les WebSocket ; sur chaque fichier,
        // car un script de fond (Worker) suit ses propres en-têtes.
        if (!reglages.internet)
            entetes["Content-Security-Policy"] =
                "default-src 'self' 'unsafe-inline' 'unsafe-eval' data: blob:; form-action 'none'"
        if (type == "text/html") {
            val page = injecter(fichier.readText().removePrefix("\uFEFF"), prelude())
            return WebResourceResponse(type, "utf-8", 200, "OK", entetes, ByteArrayInputStream(page.toByteArray()))
        }
        val taille = fichier.length()
        val texte = type.startsWith("text/") || type.endsWith("javascript") || type.endsWith("json") || type.endsWith("xml")
        entetes["Accept-Ranges"] = "bytes"
        // Les vidéos demandent des morceaux du fichier pour boucler ou avancer.
        val plage = request.requestHeaders.entries.firstOrNull { it.key.equals("Range", true) }?.value
        val bornes = plage?.let { Regex("""bytes=(\d+)-(\d*)""").matchEntire(it.trim()) }
        if (bornes != null && taille > 0) {
            val debut = bornes.groupValues[1].toLong()
            val fin = (bornes.groupValues[2].toLongOrNull() ?: (taille - 1)).coerceAtMost(taille - 1)
            if (debut in 0..fin) {
                val flux = fichier.inputStream()
                flux.channel.position(debut)
                entetes["Content-Range"] = "bytes $debut-$fin/$taille"
                entetes["Content-Length"] = (fin - debut + 1).toString()
                return WebResourceResponse(type, null, 206, "Partial Content", entetes, Limite(flux, fin - debut + 1))
            }
        }
        entetes["Content-Length"] = taille.toString()
        return WebResourceResponse(type, if (texte) "utf-8" else null, 200, "OK", entetes, fichier.inputStream())
    }

    private fun prelude() =
        "<script>window.__ecranDepart=" + sur(etat) + ";window.__ecranImages=" + reglages.images +
            ";window.__ecranMuet=" + !reglages.son + ";window.__ecranHorsLigne=" + !reglages.internet + ";" + pont + "</script>"

    private val pont by lazy { context.assets.open("fonds_html/pont.js").bufferedReader().use { it.readText() } }
}

/** Un JSON collé dans une page ne doit pas pouvoir fermer sa balise `<script>`. */
private fun sur(json: String) = json.replace("<", "\\u003c").replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")

private fun injecter(page: String, ajout: String): String {
    val tete = Regex("<head\\b[^>]*>", RegexOption.IGNORE_CASE).find(page)
        ?: Regex("<html\\b[^>]*>", RegexOption.IGNORE_CASE).find(page)
        ?: Regex("<!doctype[^>]*>", RegexOption.IGNORE_CASE).find(page)
    val ou = tete?.range?.last?.plus(1) ?: 0
    return page.substring(0, ou) + ajout + page.substring(ou)
}

private class Limite(flux: InputStream, private var reste: Long) : FilterInputStream(flux) {
    override fun read(): Int {
        if (reste <= 0) return -1
        return super.read().also { if (it >= 0) reste-- }
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (reste <= 0) return -1
        return super.read(b, off, minOf(len.toLong(), reste).toInt()).also { if (it > 0) reste -= it }
    }

    override fun available() = minOf(super.available().toLong(), reste).toInt()
}

private fun typeMime(extension: String) =
    when (extension) {
        "html", "htm", "xhtml" -> "text/html"
        "js", "mjs" -> "text/javascript"
        "css" -> "text/css"
        "json" -> "application/json"
        "svg" -> "image/svg+xml"
        "png" -> "image/png"
        "jpg", "jpeg" -> "image/jpeg"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "ico" -> "image/x-icon"
        "mp4", "m4v" -> "video/mp4"
        "webm" -> "video/webm"
        "mp3" -> "audio/mpeg"
        "ogg", "oga" -> "audio/ogg"
        "wav" -> "audio/wav"
        "woff" -> "font/woff"
        "woff2" -> "font/woff2"
        "ttf" -> "font/ttf"
        "otf" -> "font/otf"
        "wasm" -> "application/wasm"
        "txt", "glsl", "frag", "vert" -> "text/plain"
        "xml" -> "text/xml"
        else -> "application/octet-stream"
    }
