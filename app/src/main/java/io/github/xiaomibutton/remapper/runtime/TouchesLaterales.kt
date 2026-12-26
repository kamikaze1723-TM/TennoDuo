package io.github.xiaomibutton.remapper.runtime

import io.github.xiaomibutton.remapper.tr
import android.accessibilityservice.AccessibilityService
import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.view.KeyEvent
import io.github.xiaomibutton.remapper.ActionKind
import io.github.xiaomibutton.remapper.ActionSpec
import io.github.xiaomibutton.remapper.AppLog
import io.github.xiaomibutton.remapper.GestureSlot
import io.github.xiaomibutton.remapper.LogArea
import io.github.xiaomibutton.remapper.SequenceConfig
import io.github.xiaomibutton.remapper.backscreen.core.RearCommands
import io.github.xiaomibutton.remapper.backscreen.dashboard.withDashboardHelper
import io.github.xiaomibutton.remapper.decodeActionSpec
import io.github.xiaomibutton.remapper.encodeActionSpec
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import rikka.shizuku.Shizuku

/** Les boutons du côté, en plus du bouton IA. */
internal enum class ToucheLaterale(private val titreFr: String, val gestes: List<GestureSlot>) {
    VOLUME_HAUT("Volume +", GestureSlot.entries),
    VOLUME_BAS("Volume −", GestureSlot.entries),

    /** Android garde toujours l’action normale de ce bouton : on ne peut qu’ajouter à la sienne. */
    ALIMENTATION("Allumage", listOf(GestureSlot.DOUBLE, GestureSlot.TRIPLE));

    val titre: String get() = tr(titreFr)
}

/** Les réglages de ces boutons, dans leur propre fichier. */
internal class ReglagesTouches(context: Context) {
    val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("touches_laterales", Context.MODE_PRIVATE)

    fun active(t: ToucheLaterale) = prefs.getBoolean("active.${t.name}", false)

    fun activer(t: ToucheLaterale, oui: Boolean) = prefs.edit().putBoolean("active.${t.name}", oui).apply()

    fun action(t: ToucheLaterale, g: GestureSlot): ActionSpec =
        prefs.getString("action.${t.name}.${g.name}", null)?.let { brut ->
            runCatching { decodeActionSpec(JSONObject(brut)) }.getOrNull()
        } ?: ActionSpec(ActionKind.NONE)

    fun regler(t: ToucheLaterale, g: GestureSlot, a: ActionSpec) {
        val cle = "action.${t.name}.${g.name}"
        prefs.edit().apply {
            if (a.kind == ActionKind.NONE) remove(cle) else putString(cle, encodeActionSpec(a).toString())
        }.apply()
    }

    fun attribue(t: ToucheLaterale, g: GestureSlot) = g in t.gestes && action(t, g).kind != ActionKind.NONE

    fun utile(t: ToucheLaterale) = active(t) && t.gestes.any { attribue(t, it) }

    fun option(cle: String, defaut: Boolean) = prefs.getBoolean(cle, defaut)

    fun reglerOption(cle: String, valeur: Boolean) = prefs.edit().putBoolean(cle, valeur).apply()

    var intervalle: Int
        get() = prefs.getInt("intervalle", 300).coerceIn(150, 800)
        set(v) = prefs.edit().putInt("intervalle", v).apply()

    var maintien: Int
        get() = prefs.getInt("maintien", 500).coerceIn(300, 1800)
        set(v) = prefs.edit().putInt("maintien", v).apply()

    fun reinitialiser() = prefs.edit().clear().apply()

    companion object {
        const val VOLUME_IMMEDIAT = "volumeImmediat"
        const val DEVERROUILLE = "deverrouille"
        const val VIBRER = "vibrer"
        const val RALLUMER = "rallumer"
    }
}

/**
 * Écoute les boutons du côté tant que le service d’accessibilité est actif.
 *
 * - Volume : le service reçoit la touche avant Android et peut la remplacer.
 * - Allumage : Android la traite avant tout le monde. Ses appuis sont seulement observés, par
 *   Shizuku, et l’écran s’allume ou s’éteint comme d’habitude.
 */
internal class TouchesLaterales(private val service: AccessibilityService) {
    private val reglages = ReglagesTouches(service)
    private val main = Handler(Looper.getMainLooper())
    private val audio = service.getSystemService(AudioManager::class.java)
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val file = Channel<Pair<ToucheLaterale, GestureSlot>>(4)
    private val suivis = HashMap<ToucheLaterale, Suivi>()
    private val veille = VeilleAlimentation { valeur, temps -> main.post { alimentation(valeur, temps) } }
    private val ecoute = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> actualiser() }
    private val shizuku = Shizuku.OnBinderReceivedListener { main.post { actualiser() } }

    val filtreVolume
        get() = reglages.utile(ToucheLaterale.VOLUME_HAUT) || reglages.utile(ToucheLaterale.VOLUME_BAS)

    fun demarrer() {
        reglages.prefs.registerOnSharedPreferenceChangeListener(ecoute)
        Shizuku.addBinderReceivedListener(shizuku)
        portee.launch { for ((touche, geste) in file) executer(touche, geste) }
        actualiser()
    }

    fun arreter() {
        reglages.prefs.unregisterOnSharedPreferenceChangeListener(ecoute)
        Shizuku.removeBinderReceivedListener(shizuku)
        suivis.values.forEach(Suivi::arreter)
        suivis.clear()
        veille.arreter()
        portee.cancel()
    }

    private fun actualiser() {
        suivis.values.forEach(Suivi::arreter)
        suivis.clear()
        (service as? ButtonAccessibilityService)?.refreshFlags()
        if (reglages.utile(ToucheLaterale.ALIMENTATION)) veille.demarrer() else veille.arreter()
    }

    private fun verrouille() = service.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false

    /** Vrai si la touche est absorbée. Appelé sur le fil principal, avant qu’Android ne règle le volume. */
    fun touche(e: KeyEvent): Boolean {
        val t =
            when (e.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> ToucheLaterale.VOLUME_HAUT
                KeyEvent.KEYCODE_VOLUME_DOWN -> ToucheLaterale.VOLUME_BAS
                else -> return false
            }
        if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0) {
            if (!permise(t, e)) {
                suivis[t]?.prise = false
                return false
            }
            val s = suivis.getOrPut(t) { Suivi(t) }
            s.prise = true
            s.appui(e.eventTime)
            return true
        }
        val s = suivis[t]?.takeIf { it.prise } ?: return false
        if (e.action == KeyEvent.ACTION_UP) {
            s.relache(e.eventTime)
            s.prise = false
        }
        return true
    }

    private fun permise(t: ToucheLaterale, e: KeyEvent): Boolean =
        reglages.utile(t) &&
            // Pendant un appel ou une sonnerie, le volume garde son rôle : couper, répondre, monter le son.
            audio.mode == AudioManager.MODE_NORMAL &&
            e.device?.isVirtual != true &&
            !(reglages.option(ReglagesTouches.DEVERROUILLE, false) && verrouille())

    private fun alimentation(valeur: Int, temps: Long) {
        if (!reglages.utile(ToucheLaterale.ALIMENTATION)) return
        val s = suivis.getOrPut(ToucheLaterale.ALIMENTATION) { Suivi(ToucheLaterale.ALIMENTATION) }
        if (valeur == 1) s.appui(temps) else if (valeur == 0) s.relache(temps)
    }

    /** Les appuis d’une touche, et le volume qu’elle règle quand son appui simple n’a pas d’action. */
    private inner class Suivi(private val t: ToucheLaterale) {
        var prise = false
        private val volume = t != ToucheLaterale.ALIMENTATION
        private val sens = if (t == ToucheLaterale.VOLUME_HAUT) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        private val regle = volume && !reglages.attribue(t, GestureSlot.SINGLE)
        private val immediat = reglages.option(ReglagesTouches.VOLUME_IMMEDIAT, true)
        private val longue = reglages.attribue(t, GestureSlot.LONG)
        private var avant: Map<Int, Int> = emptyMap()
        private val moteur =
            GestureEngine(
                reglages.intervalle.toLong(),
                reglages.maintien.toLong(),
                20,
                reglages.attribue(t, GestureSlot.DOUBLE),
                reglages.attribue(t, GestureSlot.TRIPLE),
                longue,
                ::geste,
            )
        private val minuterie = Runnable {
            moteur.advance(SystemClock.uptimeMillis())
            programmer()
        }
        private val repetition =
            object : Runnable {
                override fun run() {
                    // Maintenu sans action d’appui long : le volume continue, comme d’habitude.
                    moteur.reset()
                    main.removeCallbacks(minuterie)
                    ajuster()
                    main.postDelayed(this, 70)
                }
            }

        fun appui(temps: Long) {
            main.removeCallbacks(minuterie)
            moteur.advance(temps)
            if (regle && !moteur.inProgress) {
                avant = if (immediat) niveaux() else emptyMap()
                if (immediat) ajuster()
            }
            moteur.key(1, temps)
            if (regle && !longue) main.postDelayed(repetition, 450)
            programmer()
        }

        fun relache(temps: Long) {
            main.removeCallbacks(repetition)
            moteur.key(0, temps)
            programmer()
        }

        fun arreter() {
            main.removeCallbacks(repetition)
            main.removeCallbacks(minuterie)
            moteur.reset()
        }

        private fun programmer() {
            main.removeCallbacks(minuterie)
            moteur.nextDeadline?.let { main.postAtTime(minuterie, it) }
        }

        private fun geste(g: GestureSlot) {
            if (!reglages.attribue(t, g)) {
                if (g == GestureSlot.SINGLE && regle && !immediat) ajuster()
                return
            }
            // Le premier appui avait déjà changé le volume : on le remet avant de lancer l’action.
            for ((flux, niveau) in avant)
                runCatching { if (audio.getStreamVolume(flux) != niveau) audio.setStreamVolume(flux, niveau, 0) }
            avant = emptyMap()
            if (file.trySend(t to g).isFailure)
                RemapperRuntime.change { it.copy(lastAction = tr("File d’actions occupée. Appuyez à nouveau.")) }
        }

        private fun ajuster() {
            runCatching { audio.adjustSuggestedStreamVolume(sens, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI) }
        }

        private fun niveaux() =
            listOf(AudioManager.STREAM_MUSIC, AudioManager.STREAM_RING, AudioManager.STREAM_NOTIFICATION, AudioManager.STREAM_ALARM)
                .associateWith { audio.getStreamVolume(it) }
    }

    private suspend fun executer(t: ToucheLaterale, g: GestureSlot) {
        val action = reglages.action(t, g)
        if (t == ToucheLaterale.ALIMENTATION && reglages.option(ReglagesTouches.RALLUMER, true)) rallumer()
        val resultat =
            try {
                lancer(action)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                tr("Action indisponible : {0}", e.message ?: e.javaClass.simpleName)
            }
        AppLog.add(LogArea.BUTTON, "${t.titre}, ${g.title.lowercase()} · $resultat")
        RemapperRuntime.change { it.copy(lastAction = resultat) }
    }

    /** Un nombre impair d’appuis laisse l’écran éteint : on le rallume pour que l’action se voie. */
    @Suppress("DEPRECATION")
    private suspend fun rallumer() {
        delay(120)
        val power = service.getSystemService(PowerManager::class.java)
        if (power.isInteractive) return
        runCatching {
            power
                .newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP,
                    "Remapper:allumage")
                .acquire(1500)
        }
        delay(350)
    }

    private suspend fun lancer(action: ActionSpec): String {
        directe(action)?.let { return it }
        val notifications = SessionNotifications(service).also { it.createChannels() }
        suspend fun avec(helper: IInputHelper): String =
            ActionDispatcher(service, notifications, helper).use { d ->
                if (reglages.option(ReglagesTouches.VIBRER, true)) d.haptic()
                if (action.kind == ActionKind.SEQUENCE)
                    withTimeoutOrNull(120_000L) { SequenceConfig.fromAction(action).run({ d.perform(it) }) }
                        ?: error(tr("La suite a pris trop de temps"))
                else {
                    // La lampe n’est connue qu’après une première réponse d’Android.
                    if (action.kind == ActionKind.FLASHLIGHT || action.value.startsWith("flash.")) delay(120)
                    d.perform(action)
                }
            }
        return if (besoinShizuku(action)) withDashboardHelper(service) { avec(it) } else avec(IInputHelper.Default())
    }

    /** Ce que le service d’accessibilité sait faire lui-même, sans attendre Shizuku. */
    private fun directe(action: ActionSpec): String? {
        val globale =
            when (action.value.takeIf { action.kind == ActionKind.CATALOG }) {
                "nav.back" -> AccessibilityService.GLOBAL_ACTION_BACK
                "nav.home" -> AccessibilityService.GLOBAL_ACTION_HOME
                "nav.recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
                "shade.notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
                "shade.quick" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
                "device.power_menu" -> AccessibilityService.GLOBAL_ACTION_POWER_DIALOG
                "device.lock" -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
                "device.screenshot" -> AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
                else -> null
            }
        if (globale != null && service.performGlobalAction(globale)) return tr("Action demandée")
        if (verrouille()) return null
        val intent =
            when (action.kind) {
                ActionKind.APP -> service.packageManager.getLaunchIntentForPackage(action.value)
                ActionKind.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
                else -> null
            } ?: return null
        return runCatching {
            service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            tr("Ouverture demandée")
        }
            .getOrNull()
    }

    private fun besoinShizuku(a: ActionSpec) =
        a.kind in
            setOf(
                ActionKind.CAMERA, ActionKind.APP, ActionKind.URL, ActionKind.SETTINGS, ActionKind.QUICK_TILE, ActionKind.SEQUENCE) ||
            (a.kind == ActionKind.CATALOG && (a.value == "device.screenshot" || a.value in ExpertDeviceActions.navigation))
}

/** Lit les appuis du bouton d’allumage dans les événements du noyau, sans jamais les bloquer. */
internal class VeilleAlimentation(private val appui: (valeur: Int, temps: Long) -> Unit) {
    private val tour = AtomicInteger()
    private val processus = java.util.Collections.synchronizedList(ArrayList<Process>())

    @Volatile private var enCours = false

    fun demarrer() {
        if (enCours || !RearCommands.isReady()) return
        enCours = true
        val moi = tour.incrementAndGet()
        thread(name = "veille-allumage", isDaemon = true) {
            var echecs = 0
            while (tour.get() == moi && RearCommands.isReady() && echecs < 5) {
                val debut = SystemClock.elapsedRealtime()
                try {
                    lire(moi)
                } catch (e: Exception) {
                    AppLog.add(LogArea.BUTTON, tr("Bouton d’allumage : lecture impossible ({0})", e.message ?: e.javaClass.simpleName))
                }
                echecs = if (SystemClock.elapsedRealtime() - debut > 60_000) 0 else echecs + 1
                if (tour.get() == moi) Thread.sleep(3000L * echecs.coerceAtLeast(1))
            }
            if (tour.get() == moi) enCours = false
        }
    }

    fun arreter() {
        tour.incrementAndGet()
        enCours = false
        synchronized(processus) {
            processus.forEach { runCatching { it.destroy() } }
            processus.clear()
        }
    }

    private fun lire(moi: Int) {
        val liste = RearCommands.exec(4000) { RearCommands.processus("/system/bin/getevent", "-p") }
        val chemins = peripheriques(liste.out).take(4)
        check(chemins.isNotEmpty()) { "bouton introuvable" }
        val lecteurs =
            chemins.map { chemin ->
                val p = RearCommands.processus("/system/bin/cat", chemin)
                processus += p
                thread(name = "allumage-lecture", isDaemon = true) {
                    runCatching {
                        evenements(p.inputStream) { valeur -> if (tour.get() == moi) appui(valeur, SystemClock.uptimeMillis()) }
                    }
                }
            }
        if (tour.get() != moi) return arreterSi(moi)
        AppLog.add(LogArea.BUTTON, tr("Bouton d’allumage : écoute active"))
        lecteurs.forEach { it.join() }
        arreterSi(moi)
    }

    private fun arreterSi(moi: Int) {
        if (tour.get() == moi)
            synchronized(processus) {
                processus.forEach { runCatching { it.destroy() } }
                processus.clear()
            }
    }

    companion object {
        private const val TAILLE = 24
        private const val EV_KEY = 1
        const val KEY_POWER = 116

        /** Les périphériques qui annoncent la touche d’allumage (0074) dans la sortie de `getevent -p`. */
        fun peripheriques(sortie: String): List<String> {
            val trouves = ArrayList<String>()
            var chemin: String? = null
            var touches = false
            for (ligne in sortie.lines()) {
                val ajout = Regex("""add device \d+: (/dev/input/event\d+)""").find(ligne)
                when {
                    ajout != null -> {
                        chemin = ajout.groupValues[1]
                        touches = false
                    }
                    Regex("""^\s+(?:[A-Z]+ )?\(?[0-9A-Z]*\)?.*\(0001\):""").containsMatchIn(ligne) -> touches = true
                    Regex("""\([0-9a-f]{4}\):""").containsMatchIn(ligne) || ligne.contains("input props") -> touches = false
                }
                if (touches && chemin != null && Regex("""(?:^|[\s:])0074\b""").containsMatchIn(ligne) && chemin !in trouves)
                    trouves += chemin
            }
            return trouves
        }

        /** Transmet les appuis sur la touche d’allumage. */
        fun evenements(flux: InputStream, recevoir: (Int) -> Unit) =
            toutesTouches(flux) { code, valeur -> if (code == KEY_POWER) recevoir(valeur) }

        /** Décode des `struct input_event` 64 bits et transmet chaque touche : son code, puis 1 à l’appui et 0 au relâchement. */
        fun toutesTouches(flux: InputStream, recevoir: (Int, Int) -> Unit) {
            val bloc = ByteArray(TAILLE)
            while (true) {
                var n = 0
                while (n < TAILLE) {
                    val lu = flux.read(bloc, n, TAILLE - n)
                    if (lu < 0) return
                    n += lu
                }
                val b = ByteBuffer.wrap(bloc).order(ByteOrder.LITTLE_ENDIAN)
                if (b.getShort(16).toInt() == EV_KEY) recevoir(b.getShort(18).toInt() and 0xffff, b.getInt(20))
            }
        }
    }
}
