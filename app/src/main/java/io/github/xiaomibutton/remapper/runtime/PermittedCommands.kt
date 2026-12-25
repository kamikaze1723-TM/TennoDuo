package io.github.xiaomibutton.remapper.runtime

import io.github.xiaomibutton.remapper.ParLangue
import io.github.xiaomibutton.remapper.tr

/** Labels and validation for shell mappings stored by older releases. */
object PermittedCommands {
    val options by ParLangue { mapOf(
        "input keyevent KEYCODE_MEDIA_PLAY_PAUSE" to tr("Lecture ou pause"),
        "input keyevent KEYCODE_MEDIA_NEXT" to tr("Piste suivante"),
        "input keyevent KEYCODE_MEDIA_PREVIOUS" to tr("Piste précédente"),
        "input keyevent KEYCODE_VOLUME_MUTE" to tr("Couper le son des médias"),
        "input keyevent KEYCODE_VOLUME_UP" to tr("Augmenter le volume des médias"),
        "input keyevent KEYCODE_VOLUME_DOWN" to tr("Diminuer le volume des médias"),
        "input keyevent KEYCODE_HOME" to tr("Écran d’accueil"),
        "input keyevent KEYCODE_BACK" to tr("Retour"),
        "getprop ro.product.model" to tr("Lire le modèle de l’appareil"),
        "getprop ro.build.version.release" to tr("Lire la version d’Android"),
    ) }

    fun accepts(command: String): Boolean = options.containsKey(command)
}
