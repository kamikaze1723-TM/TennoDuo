package io.github.xiaomibutton.remapper

import android.app.Activity
import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun ActionPicker(slot: GestureSlot, current: ActionSpec, dismiss: () -> Unit, allowSequence: Boolean = true, save: (ActionSpec) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val icons = remember(context, configuration.densityDpi, configuration.uiMode) { PickerIconCache() }
    val browserState = rememberSaveableStateHolder()
    var categoryName by rememberSaveable(slot.name) { mutableStateOf<String?>(null) }
    var catalogId by rememberSaveable(slot.name) { mutableStateOf<String?>(null) }
    var choosingCatalogApp by rememberSaveable(catalogId) { mutableStateOf(false) }
    var provider by rememberSaveable { mutableStateOf<String?>(null) }
    var problem by rememberSaveable { mutableStateOf<String?>(null) }
    val category = categoryName?.let(ActionKind::valueOf)
    val catalog = catalogId?.let(ActionLibrary::find)
    val atHome = category == null && catalog == null
    val shortcutCreator = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            scope.launch {
                try {
                    @Suppress("DEPRECATION")
                    val intent = data.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT) ?: Intent(data).also {
                        it.removeExtra(Intent.EXTRA_SHORTCUT_NAME)
                        it.removeExtra(Intent.EXTRA_SHORTCUT_ICON)
                        it.removeExtra(Intent.EXTRA_SHORTCUT_ICON_RESOURCE)
                        require(it.component != null || it.data != null ||
                            (it.action != null && it.action != Intent.ACTION_CREATE_SHORTCUT)) {
                            tr("L’app n’a renvoyé aucun raccourci exécutable")
                        }
                    }
                    val encoded = intent.toUri(Intent.URI_INTENT_SCHEME)
                    val stored = Intent.parseUri(encoded, Intent.URI_INTENT_SCHEME)
                    require(intent.clipData == null && intent.extras?.keySet().orEmpty() == stored.extras?.keySet().orEmpty()) {
                        tr("L’app a renvoyé un raccourci impossible à enregistrer comme URI d’intent Android")
                    }
                    val label = shortcutLabel(data.getStringExtra(Intent.EXTRA_SHORTCUT_NAME))
                    val action = ActionSpec(ActionKind.SHORTCUT, encoded, label = label)
                    validateAction(action)
                    withContext(Dispatchers.IO) { runCatching { rememberShortcutArtwork(context, data, encoded, provider) } }
                    save(action)
                } catch (e: Exception) { problem = e.localizedMessage ?: tr("Le raccourci n’a pas pu être lu") }
            }
        }
    }
    fun pick(choice: Choice) {
        try {
            if (choice.action != null) { validateAction(choice.action); save(choice.action) }
            else {
                provider = choice.provider?.flattenToString()
                shortcutCreator.launch(Intent(Intent.ACTION_CREATE_SHORTCUT).setComponent(choice.provider))
            }
        } catch (e: Exception) { problem = e.localizedMessage ?: tr("Cette entrée est indisponible") }
    }
    fun basic(kind: ActionKind) {
        when (kind) {
            ActionKind.NONE, ActionKind.CAMERA, ActionKind.FLASHLIGHT -> save(ActionSpec(kind))
            else -> categoryName = kind.name
        }
    }
    fun openCatalog(item: CatalogAction) {
        if (item.parameter == ActionParameter.NONE && item.requirement.isBlank() && item.hint.isBlank()) {
            val action = ActionSpec(ActionKind.CATALOG, item.id, label = item.title)
            try { validateAction(action); save(action) } catch (e: Exception) { problem = e.message }
        } else catalogId = item.id
    }
    fun goBack() {
        if (choosingCatalogApp) choosingCatalogApp = false
        else if (atHome) dismiss() else { categoryName = null; catalogId = null; problem = null }
    }

    val title = if (choosingCatalogApp) tr("Choisir une application") else catalog?.title ?: category?.title ?: tr("Choisir une action")
    EditorPage(title, slot.title, atHome, ::goBack) {
        problem?.let {
            Text(it, Modifier.padding(horizontal = ScreenGutter, vertical = 8.dp),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
        when {
            category == ActionKind.SEQUENCE && allowSequence -> SequenceEditor(slot, current, save)
            catalog != null -> key(catalog.id) {
                CatalogEditor(catalog, current, icons, choosingCatalogApp, { choosingCatalogApp = it }, save)
            }
            category == null -> browserState.SaveableStateProvider("actions") {
                ActionBrowser(slot, icons, allowSequence, ::basic, ::openCatalog, ::pick)
            }
            category in setOf(ActionKind.APP, ActionKind.SHORTCUT, ActionKind.SETTINGS, ActionKind.QUICK_TILE) ->
                ChoiceList(category, icons, ::pick)
            else -> key(category) {
                var value by rememberSaveable { mutableStateOf(if (category == current.kind) current.value else "") }
                Column(
                    Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(ScreenGutter),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (category == ActionKind.DND || category == ActionKind.SILENT) {
                        Panel {
                            SettingRow(tr("Accès Ne pas déranger"),
                                tr("Nécessaire pour les interruptions et certains changements du mode silencieux."), icon = R.drawable.action_do_not_disturb_on)
                            SecondaryButton(tr("Ouvrir l’accès Ne pas déranger"), {
                                try { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
                                catch (_: Exception) { problem = tr("Ce paramètre est indisponible") }
                            }, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
                        }
                    } else {
                        val website = category == ActionKind.URL
                        EditorField(value, { value = it; problem = null }, modifier = Modifier.fillMaxWidth(),
                            label = { Text(if (website) tr("Adresse du site") else tr("URI d’intent")) }, maxLines = 5)
                        QuietText(if (website) "https://example.org" else "intent:#Intent;action=android.settings.DISPLAY_SETTINGS;end")
                    }
                    PrimaryButton(tr("Enregistrer l’action"), {
                        val action = ActionSpec(category, value.trim())
                        try { validateAction(action); save(action) }
                        catch (e: Exception) { problem = e.localizedMessage ?: tr("Action invalide") }
                    }, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

