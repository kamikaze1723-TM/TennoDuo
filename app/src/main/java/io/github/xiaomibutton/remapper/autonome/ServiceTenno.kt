package io.github.xiaomibutton.remapper.autonome

import android.content.ComponentName
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.ParcelFileDescriptor
import android.os.Process
import moe.shizuku.api.BinderContainer
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService
import moe.shizuku.server.IShizukuServiceConnection
import rikka.shizuku.ShizukuApiConstants
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.system.exitProcess

/**
 * Le service privilégié de TennoDuo, quand Shizuku n’est pas là. Il parle le même langage que Shizuku : le reste de
 * l’app ne voit pas la différence. Il ne sert qu’à TennoDuo ; tout autre appelant est refusé.
 */
internal class ServiceTenno(private val lancement: Lancement) : IShizukuService.Stub() {
    private val main = Handler(Looper.getMainLooper())
    private val travail = Executors.newSingleThreadExecutor()
    private val enfants = HashMap<String, Enfant>()

    private fun verifier() {
        val uid = Binder.getCallingUid()
        if (uid != lancement.uid && uid != Process.myUid()) throw SecurityException("TennoDuo only")
    }

    // La transaction 1 (appel relayé vers un service d’Android) ne sert pas à TennoDuo : elle n’est pas proposée.
    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code in IBinder.FIRST_CALL_TRANSACTION..IBinder.LAST_CALL_TRANSACTION) verifier()
        return super.onTransact(code, data, reply, flags)
    }

    override fun getVersion() = ShizukuApiConstants.SERVER_VERSION
    override fun getUid() = Process.myUid()
    override fun checkSelfPermission() = true
    override fun shouldShowRequestPermissionRationale() = false
    override fun getSELinuxContext(): String =
        Class.forName("android.os.SELinux").getMethod("getContext").invoke(null) as String
    override fun getSystemProperty(name: String, defaultValue: String?): String =
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java, String::class.java)
            .invoke(null, name, defaultValue.orEmpty()) as String

    override fun attachApplication(application: IShizukuApplication?, args: Bundle?) {
        application?.bindApplication(Bundle().apply {
            putInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_UID, Process.myUid())
            putInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_VERSION, ShizukuApiConstants.SERVER_VERSION)
            putInt(ShizukuApiConstants.BIND_APPLICATION_SERVER_PATCH_VERSION, ShizukuApiConstants.SERVER_PATCH_VERSION)
            putString(ShizukuApiConstants.BIND_APPLICATION_SERVER_SECONTEXT, runCatching { getSELinuxContext() }.getOrNull())
            putBoolean(ShizukuApiConstants.BIND_APPLICATION_PERMISSION_GRANTED, true)
            putBoolean(ShizukuApiConstants.BIND_APPLICATION_SHOULD_SHOW_REQUEST_PERMISSION_RATIONALE, false)
        })
        proprietaire = application?.asBinder()
    }

    @Volatile private var proprietaire: IBinder? = null

    override fun requestPermission(requestCode: Int) {
        val app = IShizukuApplication.Stub.asInterface(proprietaire ?: return)
        app.dispatchRequestPermissionResult(requestCode, Bundle().apply {
            putBoolean(ShizukuApiConstants.REQUEST_PERMISSION_REPLY_ALLOWED, true)
        })
    }

    override fun newProcess(cmd: Array<String>, env: Array<String>?, dir: String?): IRemoteProcess =
        Commande(Runtime.getRuntime().exec(cmd, env, dir?.let(::File)), proprietaire)

    override fun addUserService(conn: IShizukuServiceConnection?, args: Bundle?): Int {
        val (cle, composant) = cible(args)
        checkNotNull(args)
        checkNotNull(conn)
        val version = args.getInt(ShizukuApiConstants.USER_SERVICE_ARG_VERSION_CODE, 1)
        val suffixe = args.getString(ShizukuApiConstants.USER_SERVICE_ARG_PROCESS_NAME).orEmpty()
        val permanent = args.getBoolean(ShizukuApiConstants.USER_SERVICE_ARG_DAEMON, true)
        synchronized(enfants) {
            val ancien = enfants[cle]
            val vivant = ancien?.binder?.pingBinder() == true
            if (ancien != null && ancien.version == version && (vivant || ancien.binder == null)) {
                ancien.suivre(conn, permanent)
                return if (args.getBoolean(ShizukuApiConstants.USER_SERVICE_ARG_NO_CREATE)) version else 0
            }
            if (args.getBoolean(ShizukuApiConstants.USER_SERVICE_ARG_NO_CREATE)) return -1
            ancien?.arreter()
            val enfant = Enfant(cle, version)
            enfants[cle] = enfant
            enfant.suivre(conn, permanent)
            travail.execute {
                try { lancement.lancerEnfant(composant.className, suffixe, enfant.jeton) }
                catch (e: Throwable) { e.printStackTrace(); enfant.arreter() }
            }
            main.postDelayed({ if (enfant.binder == null) enfant.arreter() }, 30_000)
        }
        return 0
    }

    override fun removeUserService(conn: IShizukuServiceConnection?, args: Bundle?): Int {
        val (cle, _) = cible(args)
        val enfant = synchronized(enfants) { enfants[cle] } ?: return 1
        if (args?.getBoolean(ShizukuApiConstants.USER_SERVICE_ARG_REMOVE, true) != false) enfant.arreter()
        else if (conn != null) enfant.oublier(conn.asBinder())
        return 0
    }

    override fun attachUserService(binder: IBinder?, options: Bundle?) {
        val jeton = options?.getString(ShizukuApiConstants.USER_SERVICE_ARG_TOKEN)
        val enfant = synchronized(enfants) { enfants.values.firstOrNull { it.jeton == jeton } }
            ?: throw IllegalArgumentException("unknown helper")
        enfant.pret(checkNotNull(binder))
    }

    private fun cible(args: Bundle?): Pair<String, ComponentName> {
        checkNotNull(args)
        @Suppress("DEPRECATION")
        val composant = checkNotNull(args.getParcelable<ComponentName>(ShizukuApiConstants.USER_SERVICE_ARG_COMPONENT))
        if (composant.packageName != lancement.paquet) throw SecurityException("TennoDuo only")
        return (args.getString(ShizukuApiConstants.USER_SERVICE_ARG_TAG) ?: composant.className) to composant
    }

    override fun exit() = arreterTout()

    fun arreterTout() {
        synchronized(enfants) { enfants.values.toList() }.forEach { it.arreter() }
        // Laisse partir la réponse à l’app.
        thread { Thread.sleep(150); exitProcess(0) }
    }

    fun presenter() {
        LienApp.appeler(lancement.paquet, lancement.uid, LienApp.ENVOI_SERVICE, Bundle().apply {
            putParcelable(LienApp.EXTRA_BINDER, BinderContainer(this@ServiceTenno))
            putBoolean(LienApp.EXTRA_TENNO, true)
        })
    }

    // Propres au gestionnaire Shizuku : sans objet ici.
    override fun checkPermission(permission: String?): Int = throw UnsupportedOperationException()
    override fun setSystemProperty(name: String?, value: String?): Unit = throw UnsupportedOperationException()
    override fun dispatchPackageChanged(intent: Intent?) = Unit
    override fun isHidden(uid: Int) = false
    override fun dispatchPermissionConfirmationResult(requestUid: Int, requestPid: Int, requestCode: Int, data: Bundle?) = Unit
    override fun getFlagsForUid(uid: Int, mask: Int) = 0
    override fun updateFlagsForUid(uid: Int, mask: Int, value: Int) = Unit

    /** Un assistant demandé par l’app, dans son processus à lui. */
    private inner class Enfant(val cle: String, val version: Int) {
        val jeton = UUID.randomUUID().toString()
        @Volatile var binder: IBinder? = null
        private var permanent = false
        private var fini = false
        private val suivis = HashMap<IBinder, IShizukuServiceConnection>()
        private val deces = IBinder.DeathRecipient { arreter() }

        fun suivre(conn: IShizukuServiceConnection, permanent: Boolean) {
            val b = conn.asBinder()
            val pret = synchronized(this) {
                this.permanent = permanent
                if (suivis.put(b, conn) == null) runCatching { b.linkToDeath({ oublier(b) }, 0) }
                binder
            }
            if (pret != null) runCatching { conn.connected(pret) }
        }

        fun oublier(b: IBinder) {
            val seul = synchronized(this) {
                suivis.remove(b)
                suivis.isEmpty() && !permanent
            }
            if (seul) arreter()
        }

        fun pret(b: IBinder) {
            val aPrevenir = synchronized(this) {
                if (fini) null else {
                    binder = b
                    suivis.values.toList()
                }
            }
            if (aPrevenir == null) return detruire(b)
            try { b.linkToDeath(deces, 0) } catch (_: Exception) { return arreter() }
            aPrevenir.forEach { runCatching { it.connected(b) } }
        }

        fun arreter() {
            val aPrevenir = synchronized(this) {
                if (fini) return
                fini = true
                suivis.values.toList().also { suivis.clear() }
            }
            synchronized(enfants) { if (enfants[cle] === this) enfants.remove(cle) }
            binder?.let { runCatching { it.unlinkToDeath(deces, 0) }; detruire(it) }
            aPrevenir.forEach { runCatching { it.died() } }
        }

        private fun detruire(b: IBinder) {
            val demande = Parcel.obtain()
            try {
                demande.writeInterfaceToken(b.interfaceDescriptor ?: return)
                b.transact(ShizukuApiConstants.USER_SERVICE_TRANSACTION_destroy, demande, null, IBinder.FLAG_ONEWAY)
            } catch (_: Exception) {
            } finally { demande.recycle() }
        }
    }

    /** Une commande lancée pour l’app ; elle s’arrête si l’app disparaît. */
    private class Commande(private val p: java.lang.Process, proprietaire: IBinder?) : IRemoteProcess.Stub() {
        private var entree: ParcelFileDescriptor? = null
        private var sortie: ParcelFileDescriptor? = null
        private var erreurs: ParcelFileDescriptor? = null

        init {
            val deces = IBinder.DeathRecipient { p.destroy() }
            if (proprietaire != null && runCatching { proprietaire.linkToDeath(deces, 0) }.isSuccess) thread(isDaemon = true) {
                runCatching { p.waitFor() }
                runCatching { proprietaire.unlinkToDeath(deces, 0) }
            }
        }

        @Synchronized override fun getOutputStream(): ParcelFileDescriptor = entree ?: run {
            val (lecture, ecriture) = ParcelFileDescriptor.createPipe()
            copier(ParcelFileDescriptor.AutoCloseInputStream(lecture), p.outputStream)
            ecriture.also { entree = it }
        }
        @Synchronized override fun getInputStream(): ParcelFileDescriptor =
            sortie ?: depuis(p.inputStream).also { sortie = it }
        @Synchronized override fun getErrorStream(): ParcelFileDescriptor =
            erreurs ?: depuis(p.errorStream).also { erreurs = it }

        private fun depuis(flux: InputStream): ParcelFileDescriptor {
            val (lecture, ecriture) = ParcelFileDescriptor.createPipe()
            copier(flux, ParcelFileDescriptor.AutoCloseOutputStream(ecriture))
            return lecture
        }

        private fun copier(de: InputStream, vers: OutputStream) {
            thread(isDaemon = true) {
                try {
                    val bloc = ByteArray(8192)
                    while (true) {
                        val n = de.read(bloc)
                        if (n < 0) break
                        vers.write(bloc, 0, n)
                        vers.flush()
                    }
                } catch (_: IOException) {
                } finally {
                    runCatching { de.close() }
                    runCatching { vers.close() }
                }
            }
        }

        override fun waitFor() = p.waitFor()
        override fun exitValue() = p.exitValue()
        override fun destroy() = p.destroy()
        override fun alive() = p.isAlive
        override fun waitForTimeout(timeout: Long, unit: String) = p.waitFor(timeout, TimeUnit.valueOf(unit))
    }
}

/** Comment le service a été lancé, et comment lancer la suite. */
internal class Lancement(val paquet: String, val uid: Int, val port: Int, val jeton: String) {
    private val apk: String = System.getenv("CLASSPATH").orEmpty()

    fun apkPresent() = File(apk).exists()

    fun lancerEnfant(classe: String, suffixe: String, jetonEnfant: String) {
        require((classe + suffixe).all { it.isLetterOrDigit() || it in "._$-" }) { "bad helper name" }
        val chemin = if (apkPresent()) apk else apkActuel()
        val commande = "CLASSPATH='$chemin' /system/bin/app_process /system/bin --nice-name='$paquet:$suffixe' " +
            "${LanceurEnfant::class.java.name} --paquet='$paquet' --uid=$uid --classe='$classe' --jeton=$jetonEnfant " +
            "</dev/null >>${Commandes.JOURNAL} 2>&1 &"
        val code = ProcessBuilder("sh", "-c", commande).start().waitFor()
        check(code == 0) { "sh exited with $code" }
    }

    /** L’app vient d’être mise à jour : le service repart avec le nouvel APK, sans repasser par le débogage sans fil. */
    fun relancer() {
        val commande = "sleep 1; " + Commandes.demarrer(apkActuel(), paquet, uid, port, jeton)
        ProcessBuilder("setsid", "sh", "-c", commande).start()
    }

    private fun apkActuel(): String {
        val lignes = ProcessBuilder("pm", "path", "--user", (uid / 100_000).toString(), paquet).start()
            .inputStream.bufferedReader().readLines().map { it.removePrefix("package:").trim() }
        return lignes.firstOrNull { it.endsWith("/base.apk") } ?: lignes.first { it.endsWith(".apk") }
    }
}

/** Les commandes envoyées au shell. */
internal object Commandes {
    const val NOM = "tennoduo_service"
    const val JOURNAL = "/data/local/tmp/tennoduo.log"

    /** Les crochets évitent que la commande se trouve elle-même. */
    const val ARRETER = "pkill -f 'tennoduo_servic[e]'; true"

    fun demarrer(apk: String, paquet: String, uid: Int, port: Int, jeton: String): String {
        require('\'' !in apk + paquet + jeton)
        return "CLASSPATH='$apk' setsid /system/bin/app_process /system/bin --nice-name=$NOM ${Serveur::class.java.name} " +
            "--paquet='$paquet' --uid=$uid --port=$port --jeton='$jeton' </dev/null >$JOURNAL 2>&1 & sleep 1"
    }
}

/** Point d’entrée du service, lancé par app_process dans le shell. */
object Serveur {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            val o = options(args)
            val lancement = Lancement(o.getValue("paquet"), o.getValue("uid").toInt(), o.getValue("port").toInt(), o.getValue("jeton"))
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper()
            val service = ServiceTenno(lancement)
            val porte = ServerSocket().apply {
                reuseAddress = true
                bind(InetSocketAddress(LOCAL, lancement.port), 8)
            }
            println("uid ${Process.myUid()}, port ${lancement.port}")
            thread(name = "porte") {
                presenter(service)
                while (true) {
                    try { repondre(porte, service, lancement) } catch (e: Throwable) { e.printStackTrace() }
                }
            }
            Looper.loop()
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        exitProcess(1)
    }

    private fun presenter(service: ServiceTenno) {
        try { service.presenter(); println("delivered") } catch (e: Throwable) { e.printStackTrace() }
    }

    /**
     * L’app frappe ici quand elle démarre, pour recevoir à nouveau le service. Rien de sensible ne passe par ce port :
     * le service n’est remis qu’au fournisseur de TennoDuo, que seul le système peut désigner.
     */
    private fun repondre(porte: ServerSocket, service: ServiceTenno, lancement: Lancement) {
        porte.accept().use { s ->
            s.soTimeout = 2000
            val recu = ByteArray(TAILLE_APPEL)
            s.getInputStream().let { e -> var n = 0; while (n < recu.size) { val k = e.read(recu, n, recu.size - n); if (k < 0) return; n += k } }
            if (!java.security.MessageDigest.isEqual(recu, lancement.jeton.toByteArray())) return
            s.getOutputStream().write(1)
        }
        if (lancement.apkPresent()) return presenter(service)
        lancement.relancer()
        porte.close()
        exitProcess(0)
    }

    /** Un jeton : 32 chiffres hexadécimaux. */
    const val TAILLE_APPEL = 32
}
