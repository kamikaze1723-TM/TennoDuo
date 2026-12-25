package io.github.xiaomibutton.remapper

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import java.net.URI
import java.util.UUID

internal enum class ActionParameter { NONE, APP, CHOICE, TEXT, AUDIO, NUMBER, POINT, APP_NUMBER, RINGTONE }

internal data class CatalogAction(
    val id: String,
    val title: String,
    val group: String,
    val parameter: ActionParameter = ActionParameter.NONE,
    val requirement: String = "",
    val choices: List<Pair<String, String>> = emptyList(),
    val hint: String = "",
)

internal object ActionLibrary {
    val actions by ParLangue { DeviceActions.actions + MediaActions.actions + InteractionActions.actions }
    private val retired by ParLangue { DeviceActions.retired.associateBy { it.id } }
    private val byId by ParLangue { actions.associateBy { it.id }.also { check(it.size == actions.size) { tr("Identifiant d’action en double") } } }
    fun find(id: String): CatalogAction? = byId[id] ?: retired[id]
    /** L’action telle qu’écrite dans le code : les icônes se choisissent d’après les mots français. */
    fun source(id: String): CatalogAction? = Langue.avec(Langue.FRANCAIS) { find(id) }

    /** Un nom enregistré dans une autre langue suit la langue actuelle ; un nom choisi par l’utilisateur reste. */
    fun libelle(id: String, enregistre: String): String {
        val titre = find(id)?.title ?: return enregistre.ifBlank { id }
        val automatique = enregistre.isBlank() || Langue.codes.any { Langue.avec(it) { find(id)?.title } == enregistre }
        return if (automatique) titre else enregistre
    }

    fun isRetired(id: String): Boolean = id in retired

    fun validate(id: String, value: String) {
        val action = requireNotNull(find(id)) { tr("Action inconnue : {0}", id) }
        when (action.parameter) {
            ActionParameter.NONE -> require(value.isEmpty()) { tr("Cette action ne prend aucun paramètre") }
            ActionParameter.APP -> validatePackage(value)
            ActionParameter.CHOICE -> require(action.choices.any { it.first == value }) { tr("Choisissez une option disponible") }
            ActionParameter.TEXT, ActionParameter.POINT -> require(value.isNotBlank()) { action.hint.ifBlank { tr("Saisissez une valeur") } }
            ActionParameter.NUMBER -> require(value.toIntOrNull() != null) { tr("Saisissez un nombre entier") }
            ActionParameter.APP_NUMBER -> {
                validatePackage(value.substringBefore('|'))
                require(value.substringAfter('|', "").toIntOrNull() in 1..3600) { tr("Saisissez un intervalle entre 1 et 3600 secondes") }
            }
            ActionParameter.AUDIO, ActionParameter.RINGTONE -> {
                val uri = URI(value)
                require(uri.scheme == "content" && !uri.authority.isNullOrBlank()) { tr("Choisissez un son dans le sélecteur d’Android") }
            }
        }
        if (action.requirement == KeyMapInterop.REQUIREMENT || id == "maps.trigger") KeyMapInterop.uid(value)
        DeviceActions.validate(id, value)
        MediaActions.validate(id, value)
        InteractionActions.validate(id, value)
    }
}

internal object KeyMapInterop {
    val REQUIREMENT get() = tr("Association Key Mapper")
    private const val PACKAGE = "io.github.sds100.keymapper"
    private const val RECEIVER = "io.github.sds100.keymapper.api.TriggerKeyMapsBroadcastReceiver"
    fun action(id: String, title: String, group: String) = CatalogAction(id, title, group,
        ActionParameter.TEXT, REQUIREMENT, hint = tr("Dans Key Mapper, configurez cette action, autorisez le déclenchement par d’autres apps, puis collez ici l’UID de l’association."))
    fun uid(value: String): UUID = UUID.fromString(value).also {
        require(it.toString().equals(value, ignoreCase = true)) { tr("Saisissez l’UID complet de l’association Key Mapper") }
    }
    fun trigger(context: Context, uuid: String): String {
        val id = uid(uuid).toString()
        val component = ComponentName(PACKAGE, RECEIVER)
        check(runCatching { context.packageManager.getReceiverInfo(component, 0).exported }.getOrDefault(false)) {
            tr("Installez Key Mapper et activez le déclenchement externe pour cette association")
        }
        context.sendBroadcast(Intent("$PACKAGE.ACTION_TRIGGER_KEYMAP_BY_UID").setComponent(component)
            .putExtra("$PACKAGE.EXTRA_KEYMAP_UID", id))
        return tr("Déclencheur envoyé à Key Mapper")
    }

    fun control(context: Context, id: String, value: String): String {
        val parts = id.split('.')
        val verb = parts.last().uppercase()
        val type = parts.getOrNull(1)
        val group = type == "group"
        val single = type == "map"
        val target = when {
            group -> "EnableGroupBroadcastReceiver"
            single -> "EnableKeyMapsBroadcastReceiver"
            else -> "PauseMappingsBroadcastReceiver"
        }
        val operation = when {
            group -> verb + "_GROUP"
            single -> verb + "_KEY_MAP"
            else -> verb + "_MAPPINGS"
        }
        val component = ComponentName(PACKAGE, "$PACKAGE.api.$target")
        check(runCatching { context.packageManager.getReceiverInfo(component, 0).exported }.getOrDefault(false)) {
            tr("Installez une version compatible de Key Mapper pour cette commande")
        }
        val intent = Intent("$PACKAGE.ACTION_$operation").setComponent(component)
        if (group || single) intent.putExtra(if (group) "$PACKAGE.EXTRA_GROUP_UID" else "$PACKAGE.EXTRA_KEYMAP_UID", uid(value).toString())
        context.sendBroadcast(intent)
        return tr("Commande envoyée à Key Mapper")
    }
}
