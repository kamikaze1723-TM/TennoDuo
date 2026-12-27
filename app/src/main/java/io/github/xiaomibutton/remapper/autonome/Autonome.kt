package io.github.xiaomibutton.remapper.autonome

import android.content.Context
import android.net.ssl.SSLSockets
import android.os.Build
import android.util.Base64
import io.github.xiaomibutton.remapper.AppLog
import io.github.xiaomibutton.remapper.LogArea
import io.github.xiaomibutton.remapper.tr
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

internal enum class Etape {
    REPOS,
    /** On attend que l’utilisateur ouvre « Associer l’appareil avec un code ». */
    RECHERCHE,
    /** La fenêtre est ouverte : il ne manque que le code. */
    CODE,
    ASSOCIATION,
    DEMARRAGE,
}

internal data class EtatAutonome(
    val etape: Etape = Etape.REPOS,
    val associe: Boolean = false,
    val message: String = "",
    val erreur: Boolean = false,
)

/** Le mode sans Shizuku : TennoDuo démarre lui-même son service, par le débogage sans fil du téléphone. */
internal object Autonome {
    private val mutable = MutableStateFlow(EtatAutonome())
    val etat: StateFlow<EtatAutonome> = mutable

    /** Le service relié en ce moment est celui de TennoDuo, pas celui de Shizuku. */
    @Volatile var relie = false
    val actif: Boolean get() = relie && Shizuku.pingBinder()

    /** Android 16 est le premier à offrir aux apps ce qu’il faut pour vérifier le code d’association. */
    val possible: Boolean get() = Build.VERSION.SDK_INT >= 36

    private fun reglages(context: Context) = context.getSharedPreferences("autonome", Context.MODE_PRIVATE)

    fun charger(context: Context) {
        mutable.update { it.copy(associe = reglages(context).getBoolean("associe", false)) }
        if (!possible) return
        Shizuku.addBinderDeadListener {
            // Shizuku vient de s’arrêter, ou notre service : s’il tourne encore, il se présente à nouveau.
            relie = false
            appeler(context)
        }
        appeler(context)
    }

    fun changer(maj: (EtatAutonome) -> EtatAutonome) = mutable.update(maj)

    /** Frappe à la porte du service, s’il a déjà été lancé : il se présente alors à l’app. */
    fun appeler(context: Context) {
        val r = reglages(context)
        val port = r.getInt("port", 0)
        val jeton = r.getString("jeton", null)
        if (port == 0 || jeton == null) return
        thread(name = "appel-service", isDaemon = true) {
            if (Shizuku.pingBinder()) return@thread
            try {
                ouvrirSocket(port).use {
                    it.getOutputStream().run { write(jeton.toByteArray()); flush() }
                    it.getInputStream().read()
                }
            } catch (_: IOException) {
                // Le service ne tourne pas : le téléphone a redémarré, ou l’utilisateur l’a arrêté.
            }
        }
    }

    @Synchronized
    private fun cle(context: Context): CleAdb {
        val r = reglages(context)
        r.getString("cle", null)?.let { texte ->
            runCatching { return CleAdb.relire(Base64.decode(texte, Base64.NO_WRAP)) }
        }
        return CleAdb.creer().also {
            r.edit().putString("cle", Base64.encodeToString(it.enregistrement, Base64.NO_WRAP)).putBoolean("associe", false).commit()
        }
    }

    private fun associe(context: Context, oui: Boolean) {
        reglages(context).edit().putBoolean("associe", oui).apply()
        mutable.update { it.copy(associe = oui) }
    }

    /** @throws CodeRefuse si le code est faux. */
    suspend fun associer(context: Context, port: Int, code: String) = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < 36) throw IOException("Android 16")
        AssociationAdb(cle(context)) { tls, etiquette, taille ->
            SSLSockets.exportKeyingMaterial(tls, etiquette, null, taille) ?: throw IOException("no keying material")
        }.associer(port, code)
        associe(context, true)
        AppLog.add(LogArea.SHIZUKU, tr("TennoDuo associé au débogage sans fil"))
    }

    /** Démarre le service. Rend null si tout va bien, sinon la raison à montrer. */
    suspend fun demarrer(context: Context): String? = withContext(Dispatchers.IO) {
        if (Shizuku.pingBinder()) return@withContext null
        val trouve = CompletableDeferred<Int>()
        val decouverte = Decouverte(context, Decouverte.CONNEXION) { if (it != null) trouve.complete(it) }
        try {
            decouverte.demarrer()
            val port = withTimeoutOrNull(12_000) { trouve.await() }
                ?: return@withContext tr("Débogage sans fil introuvable. Vérifiez qu’il est activé et que le Wi-Fi est connecté.")
            lancer(context, port)
        } catch (e: CancellationException) {
            throw e
        } catch (_: AssociationPerdue) {
            associe(context, false)
            tr("Le téléphone ne reconnaît plus TennoDuo. Refaites l’association.")
        } catch (e: Exception) {
            tr("Le service n’a pas démarré ({0}).", e.message ?: e.javaClass.simpleName)
        } finally { decouverte.arreter() }
    }

    private suspend fun lancer(context: Context, port: Int): String? {
        val infos = context.applicationInfo
        val porte = Random.nextInt(20_000, 32_000)
        val jeton = UUID.randomUUID().toString().replace("-", "")
        reglages(context).edit().putInt("port", porte).putString("jeton", jeton).commit()
        ClientAdb(port, cle(context)).use { adb ->
            adb.shell(Commandes.ARRETER)
            adb.shell(Commandes.demarrer(infos.sourceDir, context.packageName, infos.uid, porte, jeton))
            repeat(40) {
                if (Shizuku.pingBinder()) {
                    AppLog.add(LogArea.SHIZUKU, tr("Service TennoDuo démarré"))
                    return null
                }
                delay(300)
            }
            val journal = adb.shell("tail -n 25 ${Commandes.JOURNAL}")
            journal.lines().filter { it.isNotBlank() }.take(12).forEach { AppLog.add(LogArea.SHIZUKU, it) }
        }
        return tr("Le service n’a pas répondu. Le détail est dans Réglages → Diagnostic → journal.")
    }

    /** Arrête notre service. Celui de Shizuku n’est jamais touché. */
    fun arreter(context: Context) {
        if (!actif) return
        reglages(context).edit().remove("port").remove("jeton").apply()
        thread(isDaemon = true) { runCatching { Shizuku.exit() } }
        AppLog.add(LogArea.SHIZUKU, tr("Service TennoDuo arrêté"))
    }
}
