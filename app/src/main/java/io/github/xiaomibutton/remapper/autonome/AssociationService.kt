package io.github.xiaomibutton.remapper.autonome

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import io.github.xiaomibutton.remapper.AppLog
import io.github.xiaomibutton.remapper.LogArea
import io.github.xiaomibutton.remapper.R
import io.github.xiaomibutton.remapper.tr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Accompagne l’association pendant que l’utilisateur est dans les réglages d’Android : la fenêtre du code se ferme
 * si on la quitte, alors le code se tape dans la notification.
 */
class AssociationService : Service() {
    private val portee = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var decouverte: Decouverte? = null
    private var travail: Job? = null
    private var limite: Job? = null
    private var port: Int? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            CHERCHER -> if (premierPlan(tr("Ouvrez « Associer l’appareil avec un code »"))) chercher()
            DEMARRER -> if (premierPlan(tr("Démarrage du service…"))) demarrer()
            CODE -> {
                val code = (RemoteInput.getResultsFromIntent(intent)?.getCharSequence(CODE) ?: intent.getStringExtra(CODE) ?: "")
                    .filter { it.isDigit() }.toString()
                if (premierPlan(tr("Vérification du code…"))) associer(code)
            }
            else -> finir("")
        }
        return START_NOT_STICKY
    }

    private fun chercher() {
        if (travail?.isActive == true) return
        arreterRecherche()
        port = null
        Autonome.changer { it.copy(etape = Etape.RECHERCHE, message = "", erreur = false) }
        decouverte = Decouverte(this, Decouverte.ASSOCIATION) { trouve -> portee.launch { portChange(trouve) } }
        try { decouverte?.demarrer() } catch (e: RuntimeException) {
            return finir(tr("Android a refusé la recherche ({0}).", e.message ?: e.javaClass.simpleName), erreur = true)
        }
        limite = portee.launch {
            delay(5 * 60_000L)
            finir(tr("Association abandonnée après 5 minutes."), erreur = true)
        }
    }

    private fun portChange(trouve: Int?) {
        if (decouverte == null || travail?.isActive == true) return
        port = trouve
        Autonome.changer { it.copy(etape = if (trouve != null) Etape.CODE else Etape.RECHERCHE) }
        premierPlan(if (trouve != null) tr("Entrez le code à 6 chiffres affiché par Android") else tr("Ouvrez « Associer l’appareil avec un code »"),
            saisie = trouve != null)
    }

    private fun associer(code: String) {
        if (travail?.isActive == true) return
        val p = port
        if (p == null) {
            // Android a pu arrêter ce service entre-temps.
            if (decouverte == null) chercher() else premierPlan(tr("Ouvrez « Associer l’appareil avec un code »"))
            return
        }
        if (code.length != 6) {
            premierPlan(tr("Le code compte 6 chiffres. Réessayez."), saisie = true)
            return
        }
        Autonome.changer { it.copy(etape = Etape.ASSOCIATION, message = "", erreur = false) }
        travail = portee.launch {
            try {
                Autonome.associer(applicationContext, p, code)
            } catch (_: CodeRefuse) {
                // Android retire l’annonce après un code faux : il faut rouvrir la fenêtre, avec un nouveau code.
                return@launch finir(tr("Code refusé. Rouvrez « Associer l’appareil avec un code » et recommencez."), erreur = true)
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                AppLog.add(LogArea.SHIZUKU, "pairing: $e")
                return@launch finir(tr("Association impossible ({0}).", e.message ?: e.javaClass.simpleName), erreur = true)
            }
            arreterRecherche()
            lancer()
        }
    }

    private fun demarrer() {
        if (travail?.isActive == true) return
        arreterRecherche()
        travail = portee.launch { lancer() }
    }

    private suspend fun lancer() {
        Autonome.changer { it.copy(etape = Etape.DEMARRAGE, message = "", erreur = false) }
        premierPlan(tr("Démarrage du service…"))
        val raison = Autonome.demarrer(applicationContext)
        finir(raison ?: tr("TennoDuo est activé, sans Shizuku."), erreur = raison != null)
    }

    private fun arreterRecherche() {
        limite?.cancel()
        limite = null
        decouverte?.arreter()
        decouverte = null
    }

    private fun finir(message: String, erreur: Boolean = false) {
        arreterRecherche()
        Autonome.changer { it.copy(etape = Etape.REPOS, message = message, erreur = erreur) }
        if (message.isNotEmpty()) AppLog.add(LogArea.SHIZUKU, message)
        stopForeground(STOP_FOREGROUND_REMOVE)
        // L’utilisateur est peut-être encore dans les réglages d’Android : le résultat reste visible.
        if (message.isNotEmpty()) runCatching {
            canal().notify(RESULTAT, base(message).setAutoCancel(true).build())
        }
        stopSelf()
    }

    private fun canal(): NotificationManager {
        val m = getSystemService(NotificationManager::class.java)
        m.createNotificationChannel(NotificationChannel(CANAL, tr("Activation sans Shizuku"), NotificationManager.IMPORTANCE_HIGH)
            .apply { setSound(null, null) })
        return m
    }

    private fun base(detail: String): Notification.Builder =
        Notification.Builder(this, CANAL)
            .setSmallIcon(R.drawable.ic_button_mono)
            .setContentTitle("TennoDuo")
            .setContentText(detail)
            .setStyle(Notification.BigTextStyle().bigText(detail))
            .setContentIntent(packageManager.getLaunchIntentForPackage(packageName)?.let {
                PendingIntent.getActivity(this, 9, it, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            })

    private fun premierPlan(detail: String, saisie: Boolean = false): Boolean {
        val m = canal()
        m.cancel(RESULTAT)
        val n = base(detail).setOngoing(true)
        if (saisie) {
            // Modifiable : Android y ajoute le code tapé.
            val reponse = PendingIntent.getForegroundService(this, 1, intention(this, CODE),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            n.addAction(Notification.Action.Builder(null, tr("Entrer le code"), reponse)
                .addRemoteInput(RemoteInput.Builder(CODE).setLabel(tr("Code à 6 chiffres")).build()).build())
        } else n.setOnlyAlertOnce(true)
        n.addAction(Notification.Action.Builder(null, tr("Annuler"),
            PendingIntent.getService(this, 2, intention(this, ANNULER), PendingIntent.FLAG_IMMUTABLE)).build())
        return try {
            if (Build.VERSION.SDK_INT >= 34) startForeground(ID, n.build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            else startForeground(ID, n.build())
            true
        } catch (e: RuntimeException) {
            finir(tr("Android a refusé de démarrer le service ({0}).", e.message ?: e.javaClass.simpleName), erreur = true)
            false
        }
    }

    override fun onDestroy() {
        arreterRecherche()
        portee.cancel()
        Autonome.changer { it.copy(etape = Etape.REPOS) }
        super.onDestroy()
    }

    companion object {
        private const val CHERCHER = "chercher"
        private const val DEMARRER = "demarrer"
        private const val CODE = "code"
        private const val ANNULER = "annuler"
        private const val CANAL = "activation"
        private const val ID = 692
        private const val RESULTAT = 693

        private fun intention(context: Context, action: String) = Intent(context, AssociationService::class.java).setAction(action)

        private fun envoyer(context: Context, intent: Intent) {
            runCatching { context.startForegroundService(intent) }.onFailure { e ->
                Autonome.changer { it.copy(message = e.message ?: e.javaClass.simpleName, erreur = true) }
            }
        }

        fun associer(context: Context) = envoyer(context, intention(context, CHERCHER))
        fun demarrer(context: Context) = envoyer(context, intention(context, DEMARRER))
        fun code(context: Context, code: String) = envoyer(context, intention(context, CODE).putExtra(CODE, code))
        fun annuler(context: Context) { context.startService(intention(context, ANNULER)) }
    }
}
