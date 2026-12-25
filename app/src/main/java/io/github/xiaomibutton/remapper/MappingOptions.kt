package io.github.xiaomibutton.remapper

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun MappingOptions(config: AppConfig, change: ((AppConfig) -> AppConfig) -> Unit) {
    val context = LocalContext.current
    val icons = remember { PickerIconCache() }
    var conditionSlot by rememberSaveable { mutableStateOf<GestureSlot?>(null) }
    var choosingApp by rememberSaveable { mutableStateOf(false) }
    var profile by rememberSaveable { mutableStateOf<String?>(null) }
    var editing by rememberSaveable { mutableStateOf<GestureSlot?>(null) }
    fun appName(pkg: String) = actionLabel(ActionSpec(ActionKind.APP, pkg), context)
    GroupTitle(tr("Quand les actions s’exécutent"))
    Panel {
        for (slot in GestureSlot.entries) {
            SettingRow(slot.title, (config.conditions[slot] ?: TriggerCondition.ALWAYS).title,
                { conditionSlot = slot }, mark = slot.mark)
            RowDivider(start = 68)
        }
        SettingRow(tr("Exécuter aussi l’action de Xiaomi"), tr("Laisse passer le bouton IA pendant les actions personnalisées"),
            { change { it.copy(keepOriginalAction = !it.keepOriginalAction) } }, mark = Mark.BUTTON, checked = config.keepOriginalAction,
            trailing = { Switch(config.keepOriginalAction, onCheckedChange = null) })
    }
    GroupTitle(tr("Profils par app"))
    Panel {
        for ((index, profileEntry) in config.profiles.entries.withIndex()) {
            val (pkg, overrides) = profileEntry
            if (index > 0) RowDivider(start = 68)
            SettingRow(appName(pkg), when (overrides.size) {
                0 -> tr("Utilise toutes les actions par défaut")
                1 -> tr("1 geste personnalisé")
                else -> tr("{0} gestes personnalisés", overrides.size)
            }, { profile = pkg }, leading = { MappedActionIcon(ActionSpec(ActionKind.APP, pkg), icons) })
        }
        if (config.profiles.size < ConfigJson.MAX_PROFILES) {
            if (config.profiles.isNotEmpty()) RowDivider(start = 68)
            SettingRow(tr("Ajouter un profil d’app"), tr("Change les gestes quand une app choisie est au premier plan"), { choosingApp = true }, mark = Mark.PLUS)
        }
    }

    conditionSlot?.let { slot ->
        RemapperDialog(onDismissRequest = { conditionSlot = null }, title = { Text(slot.title) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                for (condition in TriggerCondition.entries) ChoiceRow(condition.title, "", {
                    change { current ->
                        current.copy(conditions = if (condition == TriggerCondition.ALWAYS) current.conditions - slot
                        else current.conditions + (slot to condition))
                    }
                    conditionSlot = null
                }) {
                    RadioButton(selected = (config.conditions[slot] ?: TriggerCondition.ALWAYS) == condition, onClick = null)
                }
            }
        }, confirmButton = { TextButton(onClick = { conditionSlot = null }) { Text(tr("Annuler")) } })
    }

    if (choosingApp) {
        EditorPage(tr("Choisir une app"), tr("Profils par app"), atRoot = true, back = { choosingApp = false }) {
            ChoiceList(ActionKind.APP, icons) { choice ->
                val pkg = choice.action?.value ?: return@ChoiceList
                change { current ->
                    if (pkg in current.profiles || current.profiles.size >= ConfigJson.MAX_PROFILES) current
                    else current.copy(profiles = current.profiles + (pkg to emptyMap()))
                }
                profile = pkg
                choosingApp = false
            }
        }
    }

    profile?.let { pkg ->
        val overrides = config.profiles[pkg] ?: return@let
        val slot = editing
        if (slot == null) RemapperDialog(
            onDismissRequest = { profile = null }, title = { Text(appName(pkg)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (gesture in GestureSlot.entries) {
                        val override = overrides[gesture]
                        ChoiceRow(gesture.title, override?.let { actionLabel(it, context) }
                            ?: tr("Par défaut · ") + actionLabel(config.action(gesture), context), { editing = gesture }) {
                            IconTile(gesture.mark)
                        }
                        if (override != null) TextButton(onClick = {
                            change { it.withProfileAction(pkg, gesture, null) }
                        }) { Text(tr("Rétablir par défaut : ") + gesture.title.lowercase()) }
                    }
                }
            },
            confirmButton = { PrimaryButton(tr("Terminé"), onClick = { profile = null }) },
            dismissButton = { TextButton(onClick = {
                profile = null
                change { it.copy(profiles = it.profiles - pkg) }
            }) { Text(tr("Supprimer le profil")) } },
        ) else ActionPicker(slot, overrides[slot] ?: config.action(slot), { editing = null }) { action ->
            change { current -> if (pkg in current.profiles) current.withProfileAction(pkg, slot, action) else current }
            editing = null
        }
    }
}
