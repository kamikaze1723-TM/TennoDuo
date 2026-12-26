package io.github.xiaomibutton.remapper

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.core.view.WindowCompat
import io.github.xiaomibutton.remapper.backscreen.RearScreenActivity
import io.github.xiaomibutton.remapper.backscreen.resetBackScreenDefaults
import io.github.xiaomibutton.remapper.backscreen.resumeRearScreen
import io.github.xiaomibutton.remapper.backscreen.dashboard.OngletArriere
import io.github.xiaomibutton.remapper.runtime.ReglagesTouches
import io.github.xiaomibutton.remapper.runtime.RemapperRuntime
import io.github.xiaomibutton.remapper.runtime.ToucheLaterale
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MISES_A_JOUR = true

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.isNavigationBarContrastEnforced = false
        RemapperRuntime.initialize(this)
        setContent {
            RemapperTheme {
                val clair = !modeSombre()
                SideEffect {
                    WindowCompat.getInsetsController(window, window.decorView).apply {
                        isAppearanceLightStatusBars = clair
                        isAppearanceLightNavigationBars = clair
                    }
                }
                RemapperApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        RemapperRuntime.uiResumed(this)
        resumeRearScreen(this)
    }

    override fun onPause() {
        RemapperRuntime.uiPaused()
        super.onPause()
    }
}

private enum class Page(private val titleFr: String, val icon: Int) {
    ACCUEIL("Accueil", R.drawable.action_home), REAR_SCREEN("Écran arrière", R.drawable.rear_ic_tile),
    BOUTONS("Boutons", R.drawable.action_touch_app), SETTINGS("Réglages", R.drawable.action_settings);

    val title: String get() = tr(titleFr)
}

@Composable
private fun PageNavigation(page: Page, pages: List<Page>, navigate: (Page) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(color = colors.surfaceContainer) {
        Column {
            Box(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(
                WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom
            )), contentAlignment = Alignment.Center) {
                Row(
                    Modifier.widthIn(max = ScreenWidth).fillMaxWidth().padding(horizontal = 12.dp)
                        .selectableGroup(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pages.forEach { item ->
                        val selected = page == item
                        val tint = if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant
                        Column(
                            Modifier.weight(1f).heightIn(min = 64.dp).clip(PanelShape)
                                .selectable(selected, role = Role.Tab) { navigate(item) }
                                .padding(horizontal = 4.dp, vertical = 7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically)
                        ) {
                            Box(
                                Modifier.size(48.dp, 28.dp).clip(CircleShape).then(
                                    if (selected) Modifier.background(colors.primaryContainer) else Modifier
                                ), contentAlignment = Alignment.Center
                            ) {
                                Icon(painterResource(item.icon), item.title.takeIf { Apparence.icones }, Modifier.size(21.dp), tint = tint)
                            }
                            if (!Apparence.icones) Text(item.title, style = MaterialTheme.typography.labelMedium, color = tint)
                        }
                    }
                }
            }
        }
    }
}

private suspend fun readBackup(context: Context, uri: Uri): AppConfig = withContext(Dispatchers.IO) {
    val input = context.contentResolver.openInputStream(uri) ?: error(tr("Impossible d’ouvrir ce fichier"))
    val bytes = ByteArrayOutputStream()
    input.use { stream ->
        val buffer = ByteArray(4096)
        var length = stream.read(buffer)
        while (length >= 0) {
            require(bytes.size() + length <= ConfigJson.MAX_BYTES) { tr("La configuration dépasse 64 Kio") }
            bytes.write(buffer, 0, length)
            length = stream.read(buffer)
        }
    }
    ConfigJson.decode(bytes.toString("UTF-8"), imported = true)
}

@Composable
private fun RemapperApp() {
    val context = LocalContext.current
    val store = remember { ConfigStore(context) }
    val config: AppConfig? by store.config.collectAsState(initial = null)
    val status by RemapperRuntime.status.collectAsState()
    val scope = rememberCoroutineScope()
    val messages = remember { SnackbarHostState() }
    val pageState = rememberSaveableStateHolder()
    val installedVersion = remember(context) { context.packageManager.getPackageInfo(context.packageName, 0).versionName }
    var updateChecked by rememberSaveable { mutableStateOf(false) }
    var updateRelease by rememberSaveable { mutableStateOf<ApkRelease?>(null) }
    var requestingInstallAccess by rememberSaveable { mutableStateOf(false) }
    val updateState by UpdateInstaller.state.collectAsState()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(updateState, lifecycle) {
        val confirmation = updateState as? UpdateState.Confirm ?: return@LaunchedEffect
        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
        UpdateInstaller.showConfirmation(context, confirmation)
    }
    val installAccess = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        requestingInstallAccess = false
        val release = updateRelease ?: return@rememberLauncherForActivityResult
        if (context.packageManager.canRequestPackageInstalls()) UpdateInstaller.start(context, release)
        else UpdateInstaller.fail(tr("Pour mettre à jour, autorisez cette app à installer depuis cette source, puis revenez ici."))
    }
    LaunchedEffect(installedVersion) {
        // Cette version modifiée a sa propre signature : l’APK du projet d’origine ne pourrait pas
        // la mettre à jour, donc elle n’est pas proposée.
        if (MISES_A_JOUR && !updateChecked && installedVersion != null) {
            updateRelease = checkForGitHubUpdate(installedVersion)
            updateChecked = true
        }
    }
    val detecte by Detection.telephone.collectAsState()
    val tel = detecte ?: remember { Detection.actualiser(context) }
    LaunchedEffect(status.shizukuAuthorized) { if (status.shizukuAuthorized) Detection.chercherIa(context) }
    val avecIa = tel.boutonIa
    val home = Page.ACCUEIL
    var page by rememberSaveable { mutableStateOf(home) }
    var rubrique by rememberSaveable { mutableStateOf<Rubrique?>(null) }
    var bouton by rememberSaveable { mutableStateOf(if (avecIa) BOUTON_IA else ToucheLaterale.VOLUME_HAUT.name) }
    // Une option peut disparaître pendant que son écran est ouvert, par exemple en cessant de tout afficher.
    LaunchedEffect(tel) {
        if (!tel.ecranArriere && page == Page.REAR_SCREEN) page = home
        if (!avecIa && bouton == BOUTON_IA) bouton = ToucheLaterale.VOLUME_HAUT.name
        if (!avecIa && rubrique == Rubrique.GESTES) rubrique = null
    }
    var demande by rememberSaveable { mutableStateOf<OngletArriere?>(null) }
    fun ouvrirRubrique(suivante: Rubrique?) {
        if (rubrique == Rubrique.DIAGNOSTIC && suivante != Rubrique.DIAGNOSTIC) RemapperRuntime.endTest()
        rubrique = suivante
    }
    fun navigate(next: Page) {
        // Appuyer sur Réglages, ou en sortir, ramène à la liste des rubriques.
        ouvrirRubrique(null)
        page = next
    }
    var slot by rememberSaveable { mutableStateOf<GestureSlot?>(null) }
    var pendingImport by remember { mutableStateOf<AppConfig?>(null) }
    var confirmReset by rememberSaveable { mutableStateOf(false) }
    var startOnBoot by rememberSaveable { mutableStateOf(StartupSettings.startOnBoot(context)) }
    fun message(text: String) { scope.launch { messages.showSnackbar(text) } }
    fun change(transform: (AppConfig) -> AppConfig) {
        scope.launch {
            runCatching { store.update(transform) }
                .onSuccess { AppLog.add(LogArea.APP, tr("Réglages enregistrés")) }
                .onFailure {
                    AppLog.add(LogArea.APP, tr("Réglages non enregistrés ({0})", it.javaClass.simpleName))
                    message(tr("Enregistrement impossible : ") + it.localizedMessage)
                }
        }
    }
    fun launchSystem(intent: Intent) {
        runCatching { context.startActivity(intent) }.onFailure { message(tr("Cet écran est indisponible sur votre appareil")) }
    }
    fun openDocumentPicker(launch: () -> Unit) {
        try {
            launch()
        } catch (_: android.content.ActivityNotFoundException) {
            message(tr("Le sélecteur de documents d’Android est indisponible sur cet appareil"))
        }
    }
    val showUpdate: @Composable () -> Unit = {
        val release = updateRelease
        if (release != null && installedVersion != null && installedVersion != release.version) {
            UpdateNotice(installedVersion, release.version, updateState, requestingInstallAccess, update = {
                if (context.packageManager.canRequestPackageInstalls()) {
                    UpdateInstaller.start(context, release)
                } else if (!requestingInstallAccess) {
                    try {
                        requestingInstallAccess = true
                        installAccess.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
                    } catch (_: RuntimeException) {
                        requestingInstallAccess = false
                        UpdateInstaller.fail(tr("Ouvrez les paramètres Android, autorisez cette app à installer des apps inconnues, puis réessayez."))
                    }
                }
            }, dismiss = { updateRelease = null })
        }
    }
    fun startRemapping() = RemapperRuntime.start(context)
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val snapshot = config
        if (uri != null && snapshot != null) scope.launch {
            runCatching {
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openOutputStream(uri, "wt") ?: error(tr("Impossible d’ouvrir la destination"))
                    stream.bufferedWriter(Charsets.UTF_8).use { it.write(ConfigJson.encode(snapshot, export = true)) }
                }
            }.onSuccess { message(tr("Configuration exportée")) }.onFailure { message(tr("Échec de l’export : ") + it.localizedMessage) }
        }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            runCatching { readBackup(context, uri) }.onSuccess { pendingImport = it }
                .onFailure { message(tr("Échec de l’import : ") + it.localizedMessage) }
        }
    }
    BackHandler(enabled = page != home && rubrique == null && slot == null && pendingImport == null) { navigate(home) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, snackbarHost = {
        SnackbarHost(messages) { data -> Snackbar(data, shape = TileShape) }
    }, bottomBar = { PageNavigation(page, Page.entries.filter { it != Page.REAR_SCREEN || tel.ecranArriere }, ::navigate) }) { insets ->
        val current = config
        if (current == null) Box(Modifier.fillMaxSize().padding(insets), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        } else pageState.SaveableStateProvider(page.name + rubrique?.name.orEmpty()) {
            Box(
                Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets),
                contentAlignment = Alignment.TopCenter
            ) {
                val pageModifier = Modifier.widthIn(max = ScreenWidth).fillMaxSize()
                    .padding(start = ScreenGutter, end = ScreenGutter, top = 15.dp, bottom = 24.dp)
                if (page == Page.REAR_SCREEN) {
                    RearScreenOverview(pageModifier, demande, { demande = null }) { feature, section ->
                        launchSystem(RearScreenActivity.intent(context, feature, section))
                    }
                } else Column(
                    pageModifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (page) {
                        Page.ACCUEIL -> {
                            PageAccueil(current, status, tel, {
                                demande = it
                                navigate(Page.REAR_SCREEN)
                            }, {
                                bouton = it
                                navigate(Page.BOUTONS)
                            }, {
                                navigate(Page.SETTINGS)
                                ouvrirRubrique(Rubrique.TELEPHONE)
                            }, ::launchSystem)
                            showUpdate()
                        }
                        Page.BOUTONS -> PageBoutons(current, status, avecIa, bouton, { bouton = it }, {
                            navigate(Page.SETTINGS)
                            ouvrirRubrique(Rubrique.GESTES)
                        }, {
                            Dashboard(current, status, { slot = it }, { on ->
                                if (on) startRemapping() else RemapperRuntime.stop(context)
                            }, ::startRemapping, { RemapperRuntime.start(context, runAlongsideXiaomi = true) },
                                ::launchSystem) { }
                        }, ::launchSystem)
                        Page.REAR_SCREEN -> Unit
                        Page.SETTINGS -> PageReglages(
                            current, status, avecIa, rubrique, ::ouvrirRubrique, installedVersion, ::change, ::launchSystem,
                            exporter = { openDocumentPicker { export.launch("xiaomi-button-config.json") } },
                            importer = {
                                openDocumentPicker {
                                    import.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                                }
                            },
                            retablirXiaomi = {
                                RemapperRuntime.stop(context)
                                message(tr("Comportement d’origine de Xiaomi rétabli"))
                            },
                            demarrage = startOnBoot,
                            reglerDemarrage = {
                                startOnBoot = it
                                StartupSettings.setStartOnBoot(context, it)
                            },
                            reinitialiser = { confirmReset = true })
                    }
                }
            }
        }
    }
    val editing = slot
    if (editing != null && config != null) key(editing) {
        ActionPicker(editing, config!!.action(editing), { slot = null }) { action ->
            change { it.withAction(editing, action) }
            slot = null
        }
    }
    val candidate = pendingImport
    if (candidate != null) RemapperDialog(
        onDismissRequest = { pendingImport = null }, title = { Text(tr("Importer la configuration ?")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(tr("Vos gestes et délais seront remplacés. Vérifiez les actions avant de réactiver la personnalisation."))
                GestureSlot.entries.forEach { s ->
                    val action = candidate.action(s)
                    Panel { SettingRow(s.title, actionLabel(action, context, detail = true)) }
                }
            }
        }, confirmButton = { PrimaryButton(tr("Importer"), onClick = {
            pendingImport = null
            scope.launch {
                RemapperRuntime.stop(context)
                runCatching { store.update { candidate.copy(enabled = false, showDiagnostics = it.showDiagnostics) } }
                    .onSuccess { message(tr("Configuration importée")) }
                    .onFailure { message(tr("Échec de l’import : ") + it.localizedMessage) }
            }
        }) }, dismissButton = { TextButton(onClick = { pendingImport = null }) { Text(tr("Annuler")) } }
    )
    if (confirmReset) RemapperDialog(
        onDismissRequest = { confirmReset = false },
        title = { Text(tr("Réinitialiser ?")) },
        text = {
            Text(tr("Les actions de tous les boutons, les délais, le démarrage, l’apparence, les fonctions de l’écran arrière et les horaires seront réinitialisés. Vos fichiers de fond d’écran restent disponibles."))
        },
        confirmButton = { PrimaryButton(tr("Réinitialiser"), onClick = {
            confirmReset = false
            scope.launch {
                RemapperRuntime.stop(context)
                runCatching {
                    resetBackScreenDefaults(context)
                    StartupSettings.reset(context)
                    Apparence.reinitialiser(context)
                    ReglagesTouches(context).reinitialiser()
                    Detection.reinitialiser(context)
                    store.reset()
                }.onSuccess {
                    startOnBoot = false
                    AppLog.add(LogArea.APP, tr("Tous les réglages ont été réinitialisés"))
                    message(tr("Réglages réinitialisés"))
                }.onFailure { error ->
                    AppLog.add(LogArea.APP, tr("Échec de la réinitialisation ({0})", error.javaClass.simpleName))
                    message(tr("Réinitialisation incomplète : ") + error.localizedMessage)
                }
            }
        }, destructive = true) },
        dismissButton = { TextButton(onClick = { confirmReset = false }) { Text(tr("Annuler")) } },
    )
}

