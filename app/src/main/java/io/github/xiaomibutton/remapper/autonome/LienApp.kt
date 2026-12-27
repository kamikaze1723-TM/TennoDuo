package io.github.xiaomibutton.remapper.autonome

import android.content.AttributionSource
import android.os.Binder
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.IInterface
import android.os.Process
import moe.shizuku.api.BinderContainer

/**
 * Le chemin du service vers l’app : son fournisseur de contenu, comme le fait Shizuku. Ce code tourne dans un processus
 * du shell, lancé par app_process, où les classes internes d’Android sont accessibles.
 */
internal object LienApp {
    const val EXTRA_BINDER = "moe.shizuku.privileged.api.intent.extra.BINDER"
    const val EXTRA_TENNO = "tennoduo:autonome"
    const val ENVOI_SERVICE = "sendBinder"
    const val ENVOI_ENFANT = "sendUserService"

    /** Appelle le fournisseur de [paquet]. L’app peut être en train de démarrer : trois essais. */
    fun appeler(paquet: String, uid: Int, methode: String, extras: Bundle): Bundle? {
        var erreur: Throwable? = null
        repeat(3) { essai ->
            if (essai > 0) Thread.sleep(700)
            try { return unAppel(paquet, uid, methode, extras) } catch (e: Throwable) { erreur = e }
        }
        throw IllegalStateException("could not reach $paquet", erreur)
    }

    private fun unAppel(paquet: String, uid: Int, methode: String, extras: Bundle): Bundle? {
        val autorite = "$paquet.shizuku"
        val utilisateur = uid / 100_000
        val am = service("activity", "android.app.IActivityManager")
        val interfaceAm = Class.forName("android.app.IActivityManager")
        val jeton = Binder()
        val porteur = interfaceAm.getMethod("getContentProviderExternal", String::class.java, Int::class.java,
            IBinder::class.java, String::class.java).invoke(am, autorite, utilisateur, jeton, autorite)
            ?: error("no provider $autorite")
        try {
            val fournisseur = porteur.javaClass.getField("provider").get(porteur) ?: error("provider not ready")
            check((fournisseur as IInterface).asBinder().pingBinder()) { "provider is dead" }
            val type = Class.forName("android.content.IContentProvider")
            val texte = String::class.java
            val reponse = if (Build.VERSION.SDK_INT >= 31) {
                val source = AttributionSource.Builder(Process.myUid()).setPackageName(SHELL).build()
                type.getMethod("call", AttributionSource::class.java, texte, texte, texte, Bundle::class.java)
                    .invoke(fournisseur, source, autorite, methode, null, extras)
            } else type.getMethod("call", texte, texte, texte, texte, texte, Bundle::class.java)
                .invoke(fournisseur, SHELL, null, autorite, methode, null, extras)
            return (reponse as Bundle?)?.apply { classLoader = BinderContainer::class.java.classLoader }
        } finally {
            runCatching {
                interfaceAm.getMethod("removeContentProviderExternalAsUser", String::class.java, IBinder::class.java, Int::class.java)
                    .invoke(am, autorite, jeton, utilisateur)
            }
        }
    }

    private fun service(nom: String, type: String): Any {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, nom)
        return checkNotNull(Class.forName("$type\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder))
    }

    private const val SHELL = "com.android.shell"
}

/** `--nom=valeur`, pour les deux programmes lancés dans le shell. */
internal fun options(args: Array<String>): Map<String, String> =
    args.filter { it.startsWith("--") && '=' in it }.associate { it.substring(2).substringBefore('=') to it.substringAfter('=') }
