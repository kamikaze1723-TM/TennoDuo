package io.github.xiaomibutton.remapper.runtime

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import io.github.xiaomibutton.remapper.backscreen.core.RearCommands
import kotlin.concurrent.thread

/**
 * Montre les touches reçues pendant un test : par l’accessibilité, et avec Shizuku directement depuis
 * les boutons physiques, pour ceux que le téléphone ne transmet pas aux apps. Rien n’est enregistré.
 */
internal class EssaiTouches(private val avecShizuku: Boolean, private val recu: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val processus = ArrayList<Process>()
    @Volatile private var actif = false

    fun demarrer() {
        actif = true
        ButtonAccessibilityService.essai = { e ->
            // Un clavier branché n’est pas concerné : ce qui y est tapé ne doit pas finir dans un rapport.
            if (e.action == KeyEvent.ACTION_DOWN && e.repeatCount == 0 && e.device?.isExternal != true)
                recu("${KeyEvent.keyCodeToString(e.keyCode)} (${e.keyCode}), scan ${e.scanCode}")
        }
        if (avecShizuku) thread(name = "essai-touches", isDaemon = true) { runCatching { lire() } }
    }

    fun arreter() {
        actif = false
        ButtonAccessibilityService.essai = null
        synchronized(processus) {
            processus.forEach { runCatching { it.destroy() } }
            processus.clear()
        }
    }

    private fun lire() {
        val liste = RearCommands.exec(4000) { RearCommands.processus("/system/bin/getevent", "-p") }
        boutonsPhysiques(liste.out).take(6).forEach { (nom, chemin) ->
            synchronized(processus) {
                if (!actif) return
                val p = RearCommands.processus("/system/bin/cat", chemin)
                processus += p
                thread(name = "essai-lecture", isDaemon = true) {
                    runCatching {
                        VeilleAlimentation.toutesTouches(p.inputStream) { code, valeur ->
                            if (valeur == 1) main.post { if (actif) recu("Shizuku: $nom, code $code (0x${code.toString(16)})") }
                        }
                    }
                }
            }
        }
    }

    companion object {
        /** Seulement les boutons du téléphone : ni l’écran tactile, ni un clavier branché. */
        fun boutonsPhysiques(sortie: String): List<Pair<String, String>> =
            sortie.split("add device").drop(1).mapNotNull { bloc ->
                val chemin = Regex("""/dev/input/event\d+""").find(bloc)?.value ?: return@mapNotNull null
                val nom = Regex("""name:\s+"([^"]*)"""").find(bloc)?.groupValues?.get(1) ?: return@mapNotNull null
                if (Regex("gpio|pwrkey|power|pmic|resin|side.?key|button", RegexOption.IGNORE_CASE).containsMatchIn(nom)) nom to chemin else null
            }
    }
}
