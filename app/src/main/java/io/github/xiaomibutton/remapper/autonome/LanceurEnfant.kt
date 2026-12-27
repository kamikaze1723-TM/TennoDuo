package io.github.xiaomibutton.remapper.autonome

import android.content.Context
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.UserHandle
import moe.shizuku.api.BinderContainer
import rikka.shizuku.ShizukuApiConstants
import kotlin.system.exitProcess

/**
 * Point d’entrée d’un assistant (lecture du bouton, écran arrière…) dans son propre processus du shell : construit la
 * classe demandée avec le contexte de l’app, la remet au service, et s’arrête avec lui.
 */
object LanceurEnfant {
    // Garder la référence, sinon l’avis de décès est perdu.
    @Suppress("unused") private var service: IBinder? = null

    @JvmStatic
    fun main(args: Array<String>) {
        try {
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper()
            val o = options(args)
            val paquet = o.getValue("paquet")
            val uid = o.getValue("uid").toInt()
            val enfant = creer(paquet, uid, o.getValue("classe"))
            val extras = Bundle().apply {
                putParcelable(LienApp.EXTRA_BINDER, BinderContainer(enfant))
                putString(ShizukuApiConstants.USER_SERVICE_ARG_TOKEN, o.getValue("jeton"))
            }
            @Suppress("DEPRECATION")
            val recu = LienApp.appeler(paquet, uid, LienApp.ENVOI_ENFANT, extras)
                ?.getParcelable<BinderContainer>(LienApp.EXTRA_BINDER)?.binder
            if (recu == null || !recu.pingBinder()) error("the service did not answer")
            service = recu
            recu.linkToDeath({ exitProcess(0) }, 0)
            Looper.loop()
        } catch (e: Throwable) {
            e.printStackTrace()
        }
        exitProcess(1)
    }

    private fun creer(paquet: String, uid: Int, classe: String): IBinder {
        val fil = Class.forName("android.app.ActivityThread")
        val systeme = fil.getMethod("getSystemContext").invoke(fil.getMethod("systemMain").invoke(null)) as Context
        val contexte = Context::class.java
            .getMethod("createPackageContextAsUser", String::class.java, Int::class.java, UserHandle::class.java)
            .invoke(systeme, paquet, Context.CONTEXT_INCLUDE_CODE or Context.CONTEXT_IGNORE_SECURITY,
                UserHandle.getUserHandleForUid(uid)) as Context
        val type = contexte.classLoader.loadClass(classe)
        return type.getConstructor(Context::class.java).newInstance(contexte) as IBinder
    }
}
