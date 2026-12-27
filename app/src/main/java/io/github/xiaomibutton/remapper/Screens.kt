package io.github.xiaomibutton.remapper

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.runtime.RemapperRuntime
import io.github.xiaomibutton.remapper.autonome.Autonome
import io.github.xiaomibutton.remapper.autonome.Etape
import io.github.xiaomibutton.remapper.runtime.RuntimeStatus
import io.github.xiaomibutton.remapper.backscreen.RearScreenActivity
import io.github.xiaomibutton.remapper.backscreen.core.isRearScreenPlatform
import io.github.xiaomibutton.remapper.backscreen.ui.AppDialogs
import io.github.xiaomibutton.remapper.backscreen.ui.Feature
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.delay

@Composable
internal fun Dashboard(
    config: AppConfig, status: RuntimeStatus, edit: (GestureSlot) -> Unit, toggle: (Boolean) -> Unit,
    resume: () -> Unit, runAlongsideXiaomi: () -> Unit, launchSystem: (Intent) -> Unit, updateNotice: @Composable () -> Unit
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val actionIcons = remember(configuration.uiMode, configuration.densityDpi) { PickerIconCache() }
    val ready = status.shizukuAuthorized
    updateNotice()
    Panel {
        val checked = config.enabled || status.startingRemap
        val toggleEnabled = ready && !status.startingRemap
        SettingRow(
            tr("Personnaliser le bouton IA"), when {
                status.running && config.keepOriginalAction -> tr("Actions personnalisées et action de Xiaomi actives")
                status.running -> tr("Actions personnalisées actives")
                status.startingRemap -> tr("Démarrage…")
                config.enabled -> tr("En pause")
                else -> tr("Comportement d’origine de Xiaomi")
            }, onClick = { toggle(!checked) }, checked = checked, enabled = toggleEnabled,
            trailing = { Switch(checked = checked, onCheckedChange = null, enabled = toggleEnabled) }
        )
        val issue = status.remapIssue
        if (!status.running && !status.startingRemap && issue != null) {
            SelectionContainer { QuietText(issue, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) }
            if (ready && issue.startsWith("Android could not verify safe button forwarding")) {
                SecondaryButton(tr("Fonctionner avec Xiaomi"), runAlongsideXiaomi, Modifier.padding(start = 16.dp, bottom = 14.dp))
            }
        }
        if (ready && config.enabled && !status.running && !status.startingRemap) {
            PrimaryButton(tr("Reprendre"), resume, Modifier.padding(start = 16.dp, bottom = 14.dp))
        }
    }
    if (!ready) ShizukuSetup(status, launchSystem)
    GroupTitle(tr("Gestes"))
    Panel {
        GestureSlot.entries.forEachIndexed { index, slot ->
            val action = config.action(slot)
            val label = if (action.kind == ActionKind.NONE && slot != GestureSlot.SINGLE) tr("Non attribué")
                else actionLabel(action, context)
            val condition = config.conditions[slot]?.takeUnless { it == TriggerCondition.ALWAYS }
            val description = condition?.let { "$label · ${it.title}" } ?: label
            LigneGeste(slot, description, action, actionIcons, ready) { edit(slot) }
            if (index < GestureSlot.entries.lastIndex) RowDivider(start = 68)
        }
    }
    if (ready && !status.running) {
        Panel {
            val events = status.events
            val message = if (events.isEmpty()) status.diagnostics
                else events.take(6).asReversed().joinToString(" · ") { eventName(it.value) }
            SettingRow(tr("Test du bouton physique"), message, mark = Mark.PULSE)
            if (status.observing) SecondaryButton(tr("Arrêter l’écoute"), RemapperRuntime::endTest,
                Modifier.padding(start = 16.dp, bottom = 14.dp))
            else if (!status.starting) SecondaryButton(tr("Tester le bouton"), { RemapperRuntime.test(context) },
                Modifier.padding(start = 16.dp, bottom = 14.dp))
        }
    }
}

@Composable
internal fun UpdateNotice(
    installed: String, available: String, state: UpdateState, requestingAccess: Boolean,
    update: () -> Unit, dismiss: () -> Unit,
) {
    Panel(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        val title = when (state) {
            is UpdateState.Downloading -> tr("Téléchargement de la mise à jour · {0} %", state.percent)
            is UpdateState.Confirm, UpdateState.Installing -> tr("Installation de la mise à jour")
            else -> tr("Mise à jour disponible")
        }
        SettingRow(title, tr("Installée {0} · Disponible {1}", installed, available))
        val inset = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
        when (state) {
            is UpdateState.Downloading -> LinearProgressIndicator(progress = { state.percent / 100f }, modifier = inset)
            is UpdateState.Confirm, UpdateState.Installing -> LinearProgressIndicator(modifier = inset)
            else -> {
                if (state is UpdateState.Failed) QuietText(state.message, inset)
                FlowRow(inset, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PrimaryButton(tr("Mettre à jour"), update, enabled = !requestingAccess)
                    TextButton(onClick = dismiss, enabled = !requestingAccess, modifier = Modifier.heightIn(min = 48.dp)) { Text(tr("Plus tard")) }
                }
            }
        }
    }
}

private fun eventName(value: Int) = when (value) { 0 -> "UP"; 1 -> "DOWN"; 2 -> "REPEAT"; else -> value.toString() }

@Composable
internal fun ShizukuSetup(status: RuntimeStatus, launchSystem: (Intent) -> Unit) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    fun openShizuku() {
        context.packageManager.getLaunchIntentForPackage(RemapperRuntime.SHIZUKU_PACKAGE)?.let(launchSystem)
    }
    val instruction = when {
        !status.shizukuInstalled -> tr("Installez et démarrez Shizuku pour attribuer des gestes.")
        !status.shizukuRunning -> tr("Démarrez le service Shizuku, puis revenez ici.")
        status.shizukuPermissionPending -> tr("En attente de confirmation.")
        Detection.lire(context).boutonIa -> tr("Autorisez l’accès pour que l’app puisse lire le bouton IA.")
        else -> tr("Autorisez l’accès pour l’écran arrière et le bouton d’allumage.")
    }
    val etatAutonome by Autonome.etat.collectAsState()
    val sansShizuku = Autonome.possible && !status.shizukuRunning
    var demande by rememberSaveable { mutableStateOf(false) }
    val deplie = demande || etatAutonome.associe || etatAutonome.etape != Etape.REPOS
    Panel(color = colors.surfaceContainerLow) {
        SettingRow(tr("Configuration de Shizuku"), instruction, mark = Mark.LINK)
        FlowRow(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            when {
                !status.shizukuInstalled -> PrimaryButton(tr("Installer Shizuku"), {
                    launchSystem(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/guide/setup/")))
                })
                !status.shizukuRunning -> PrimaryButton(tr("Démarrer Shizuku"), ::openShizuku)
                else -> {
                    PrimaryButton(tr("Autoriser Shizuku"), { RemapperRuntime.requestShizuku(context) },
                        enabled = !status.shizukuPermissionPending)
                    TextButton(onClick = ::openShizuku, modifier = Modifier.heightIn(min = 48.dp)) { Text(tr("Ouvrir Shizuku")) }
                }
            }
        }
        if (sansShizuku && !deplie) TextButton({ demande = true }, Modifier.padding(start = 8.dp, bottom = 10.dp).heightIn(min = 48.dp)) {
            Text(tr("Activer sans Shizuku"))
        }
        val diagnostic = status.diagnostics
        if (diagnostic.isNotBlank() && status.shizukuRunning && !status.shizukuPermissionPending) {
            SelectionContainer { QuietText(diagnostic, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) }
        }
    }
    if (sansShizuku && deplie) CarteAutonome(launchSystem)
}

@Composable
internal fun Diagnostics(status: RuntimeStatus, launchSystem: (Intent) -> Unit, showsButton: Boolean) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val date = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.getDefault()) }
    if (showsButton) {
        GroupTitle(tr("Personnalisation du bouton"))
    }
    if (!showsButton) {
        Panel {
            SettingRow(if (status.autonome) tr("Accès avancé") else "Shizuku", when {
                status.autonome -> tr("Donné par TennoDuo, sans Shizuku")
                status.shizukuAuthorized -> tr("Autorisé")
                status.shizukuRunning -> tr("Démarré · autorisez l’accès dans Écran arrière")
                else -> tr("Déconnecté")
            }, mark = Mark.LINK)
        }
    } else if (!status.shizukuAuthorized) ShizukuSetup(status, launchSystem)
    else {
        Panel(color = colors.surfaceContainerLow) {
            SettingRow(tr("Connexion d’entrée"), if (status.autonome) tr("Donné par TennoDuo, sans Shizuku") else tr("Shizuku autorisé"), mark = Mark.LINK)
            RowDivider(start = 68)
            SettingRow(tr("État du bouton"), when {
                status.running -> tr("Personnalisation active")
                status.observing -> tr("Test en lecture seule actif")
                status.starting -> tr("Connexion à la source d’entrée…")
                else -> tr("Prêt à tester")
            }, mark = Mark.PULSE)
        }
    }
    if (showsButton && status.shizukuAuthorized && status.diagnostics.isNotBlank()) SelectionContainer {
        QuietText(status.diagnostics, Modifier.padding(horizontal = 4.dp))
    }
    if (showsButton) GroupTitle(tr("Test du bouton en direct"))
    if (showsButton) Panel {
        SettingRow(tr("Bouton visé"), tr("gpio-keys · code Linux 689 (0x2B1)"), mark = Mark.BUTTON)
        if (status.observing) {
            SecondaryButton(tr("Arrêter l’écoute"), RemapperRuntime::endTest, Modifier.padding(start = 16.dp, bottom = 14.dp))
        } else if (!status.running && !status.starting && status.shizukuAuthorized) {
            QuietText(tr("Écoute jusqu’à 60 secondes sans changer le comportement normal du bouton."),
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 8.dp))
            PrimaryButton(tr("Écouter sans personnaliser"), { RemapperRuntime.test(context) },
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp))
        }
        RowDivider()
        if (status.events.isEmpty()) QuietText(
            when {
                status.running || status.observing -> tr("Appuyez sur le bouton IA pour voir ses événements.")
                status.starting -> tr("Connexion à la source d’entrée…")
                status.shizukuAuthorized -> tr("Lancez l’écoute ou activez la personnalisation pour voir les événements.")
                else -> tr("Terminez la configuration pour tester le bouton.")
            }, Modifier.padding(16.dp)
        ) else Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            status.events.take(12).forEach { event ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.End)) {
                    Text(eventName(event.value), Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                        color = colors.primary, fontFamily = FontFamily.Monospace)
                    Text(date.format(Date(event.wallTimeMs)), style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant, fontFamily = FontFamily.Monospace)
                }
            }
        }
        if (status.lastAction.isNotBlank()) {
            RowDivider()
            SettingRow(tr("Dernière action"), status.lastAction)
        }
    }
    if (showsButton && (status.running || status.observing || status.starting)) {
        PrimaryButton(tr("Désactivation d’urgence"), { RemapperRuntime.stop(context) }, Modifier.fillMaxWidth(), destructive = true)
    }
    if (Detection.lire(context).ecranArriere && isRearScreenPlatform()) {
        var rearText by remember { mutableStateOf(AppDialogs.diagnosticsText(context)) }
        LaunchedEffect(Unit) {
            while (true) {
                rearText = AppDialogs.diagnosticsText(context)
                delay(1000)
            }
        }
        GroupTitle(tr("Écran arrière"))
        Panel {
            SelectionContainer {
                Text(rearText, Modifier.fillMaxWidth().padding(16.dp), style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, fontFamily = FontFamily.Monospace)
            }
            SecondaryButton(tr("Ouvrir les réglages de l’écran arrière"), {
                launchSystem(RearScreenActivity.intent(context, Feature.WALLPAPER))
            }, Modifier.padding(start = 16.dp, bottom = 14.dp))
        }
    }
    DiagnosticsLogSection()
    if (showsButton) GroupTitle(tr("Dépannage"))
    if (showsButton) Panel {
        SettingRow(tr("Aucun événement du bouton IA"),
            tr("Arrêtez l’Expert System Bridge de Key Mapper s’il est actif, puis relancez un test."), icon = R.drawable.action_info)
        RowDivider(start = 68)
        SettingRow(tr("Après un redémarrage du téléphone"), tr("Démarrez Shizuku, puis revenez ici et touchez « Reprendre »."),
            icon = R.drawable.action_replay)
    }
}

@Composable
internal fun TimingControl(title: String, description: String, value: Int, limits: IntRange, step: Int, save: (Int) -> Unit) {
    var position by remember(value) { mutableFloatStateOf(value.toFloat()) }
    val colors = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            Text("${position.roundToInt()} ms", Modifier.background(colors.primaryContainer, CircleShape)
                .padding(horizontal = 10.dp, vertical = 5.dp), style = MaterialTheme.typography.labelMedium,
                color = colors.onPrimaryContainer)
        }
        QuietText(description)
        Slider(position, { position = it }, valueRange = limits.first.toFloat()..limits.last.toFloat(),
            steps = (limits.last - limits.first) / step - 1, onValueChangeFinished = { save(position.roundToInt()) },
            colors = SliderDefaults.colors(activeTickColor = Color.Transparent, inactiveTickColor = Color.Transparent),
            modifier = Modifier.semantics { contentDescription = title })
    }
}

@Composable
internal fun ReglagesDelais(config: AppConfig, change: ((AppConfig) -> AppConfig) -> Unit) {
    Panel {
        TimingControl(tr("Intervalle entre appuis"), tr("Écart maximal entre deux appuis. À 0 ms, chaque appui compte seul."),
            config.doubleMs, ConfigJson.doubleRange, 10) { ms -> change { it.copy(doubleMs = ms) } }
        RowDivider()
        TimingControl(tr("Appui long"), tr("Durée de maintien avant l’appui long. À 0 ms, il se déclenche dès la pression."),
            config.longMs, ConfigJson.longRange, 25) { ms -> change { it.copy(longMs = ms) } }
        RowDivider()
        TimingControl(tr("Anti-rebond"), tr("Ignore les rebonds après le relâchement. À 0 ms, ce filtre est désactivé."),
            config.debounceMs, ConfigJson.debounceRange, 5) { ms -> change { it.copy(debounceMs = ms) } }
        RowDivider()
        SettingRow(tr("Retour haptique"), tr("Vibre quand un geste est reconnu"), { change { it.copy(haptics = !it.haptics) } },
            checked = config.haptics, icon = R.drawable.action_vibration,
            trailing = { Switch(config.haptics, onCheckedChange = null) })
    }
}

@Composable
internal fun ReglagesAutorisations(status: RuntimeStatus, launchSystem: (Intent) -> Unit) {
    val context = LocalContext.current
    Panel {
        SettingRow(tr("Service d’accessibilité"), if (status.accessibilityConnected) tr("Activé")
            else tr("Nécessaire pour les boutons de volume et d’allumage, et pour les profils par app"),
            { RemapperRuntime.openAccessibility(context) }, icon = R.drawable.action_accessibility_new)
        RowDivider(start = 68)
        SettingRow(tr("Interactions avec l’interface"), tr("Facultatif. Permet aux actions sur les éléments d’app et le volet de lire la fenêtre active déverrouillée."),
            { RemapperRuntime.enableUiActions(context, !status.uiActionsEnabled) }, checked = status.uiActionsEnabled,
            icon = R.drawable.action_touch_app, trailing = { Switch(status.uiActionsEnabled, onCheckedChange = null) })
        RowDivider(start = 68)
        SettingRow(tr("Accès Ne pas déranger"), tr("Nécessaire pour Ne pas déranger et certains changements du mode silencieux"), {
            launchSystem(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
        }, icon = R.drawable.action_do_not_disturb_on)
        RowDivider(start = 68)
        val allowNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        SettingRow(tr("Notifications"), tr("Facultatif. Affiche le bouton Arrêter et les actions qui demandent un appui."), {
            if (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) allowNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
            else launchSystem(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
        }, icon = R.drawable.action_notifications)
        RowDivider(start = 68)
        SettingRow(tr("Infos sur l’app"), tr("Activez le démarrage automatique et choisissez « Aucune restriction » pour la batterie si HyperOS le propose."), {
            launchSystem(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + context.packageName)))
        }, icon = R.drawable.action_info)
    }
}

@Composable
internal fun StartupPreference(enabled: Boolean, toggle: (Boolean) -> Unit) {
    Panel {
        SettingRow(
            tr("Lancer au démarrage"),
            tr("Après un redémarrage, attend Shizuku et rétablit les fonctions laissées actives. Le démarrage automatique de HyperOS doit aussi être autorisé."),
            { toggle(!enabled) },
            checked = enabled,
            icon = R.drawable.action_replay,
            trailing = { Switch(enabled, onCheckedChange = null) },
        )
        RowDivider(start = 68)
        SettingRow(tr("À l’ouverture de l’app"), tr("Les fonctions actives reprennent dès que Shizuku est prêt"),
            icon = R.drawable.rear_ic_check_circle)
    }
}

