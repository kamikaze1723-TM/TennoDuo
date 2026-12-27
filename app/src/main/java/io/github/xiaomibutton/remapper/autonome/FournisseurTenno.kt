package io.github.xiaomibutton.remapper.autonome

import android.os.Binder
import android.os.Bundle
import android.os.Process
import moe.shizuku.api.BinderContainer
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuApiConstants
import rikka.shizuku.ShizukuProvider

/**
 * Reçoit le service de Shizuku, ou celui de TennoDuo. Le manifeste réserve ce fournisseur au shell et au système
 * (INTERACT_ACROSS_USERS_FULL).
 */
class FournisseurTenno : ShizukuProvider() {
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (method == LienApp.ENVOI_ENFANT) return enfant(extras ?: return null)
        val libre = method == METHOD_SEND_BINDER && !Shizuku.pingBinder()
        // Avant : les fonctions de l’app sont prévenues pendant l’appel.
        if (libre) Autonome.relie = extras?.getBoolean(LienApp.EXTRA_TENNO) == true
        return super.call(method, arg, extras)
    }

    private fun enfant(extras: Bundle): Bundle? {
        val uid = Binder.getCallingUid()
        if (uid != SHELL && uid != 0 && uid != Process.myUid() || !Autonome.relie) return null
        extras.classLoader = BinderContainer::class.java.classLoader
        @Suppress("DEPRECATION")
        val binder = extras.getParcelable<BinderContainer>(LienApp.EXTRA_BINDER)?.binder ?: return null
        Shizuku.attachUserService(binder, Bundle().apply {
            putString(ShizukuApiConstants.USER_SERVICE_ARG_TOKEN, extras.getString(ShizukuApiConstants.USER_SERVICE_ARG_TOKEN))
        })
        return Bundle().apply { putParcelable(LienApp.EXTRA_BINDER, BinderContainer(Shizuku.getBinder())) }
    }

    private companion object { const val SHELL = 2000 }
}
