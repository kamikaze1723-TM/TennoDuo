package io.github.xiaomibutton.remapper.backscreen.dashboard

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import io.github.xiaomibutton.remapper.*
import io.github.xiaomibutton.remapper.R
import io.github.xiaomibutton.remapper.backscreen.battery.BatterySettings
import io.github.xiaomibutton.remapper.backscreen.camera.CameraSettings
import io.github.xiaomibutton.remapper.backscreen.core.FeatureSettings
import io.github.xiaomibutton.remapper.backscreen.core.KeeperService
import io.github.xiaomibutton.remapper.backscreen.core.ShizukuState
import io.github.xiaomibutton.remapper.backscreen.mirror.MirrorSettings
import io.github.xiaomibutton.remapper.backscreen.mirror.QuickSwitchTile
import io.github.xiaomibutton.remapper.backscreen.notifications.NotificationAccess
import io.github.xiaomibutton.remapper.backscreen.notifications.NotificationSettings
import io.github.xiaomibutton.remapper.backscreen.notifications.RearNotificationListener
import io.github.xiaomibutton.remapper.backscreen.rear.RearHostActivity
import io.github.xiaomibutton.remapper.backscreen.ui.Feature
import io.github.xiaomibutton.remapper.backscreen.wallpaper.WallpaperSettings
import kotlinx.coroutines.delay

private enum class LayerSettings(private val label: String, val icon: Int, val page: Page? = null) {
    BACKGROUND("Background", R.drawable.rear_ic_image),
    GLANCE("Horloge et cartes", R.drawable.action_alarm),
    MUSIC("Now playing", R.drawable.action_music_note, Page.MUSIC),
    LIVE("Activités en direct et notifications", R.drawable.action_view_agenda, Page.LIVE),
    CONTROLS("Centre de contrôle", R.drawable.action_tune, Page.CONTROLS),
    APPS("Ouvrir une app", R.drawable.action_open_in_new, Page.APPS),
    SHARED("Notes et photos épinglées", R.drawable.action_open_with, Page.SHARED),
    CONNECTIONS("Cartes connectées et anneaux", R.drawable.action_link, Page.CONNECTIONS),
    SHORTCUTS("Raccourcis des panneaux", R.drawable.action_view_carousel),
    AMBIENT("Always-on et mode poche", R.drawable.action_nightlight),
    PROFILES("Profils automatiques", R.drawable.action_alarm),
    ELEMENTS("Éléments libres", R.drawable.action_touch_app),
    PANELS("Style des panneaux", R.drawable.action_view_agenda),
    THEMES("Thèmes", R.drawable.action_apps);

    val title get() = fr(label)
}

/** Les rubriques de l’écran arrière, sous l’aperçu. */
internal enum class OngletArriere(private val titreFr: String) {
    FOND("Fond"),
    HORLOGE("Horloge"),
    ELEMENTS("Éléments"),
    PANNEAUX("Panneaux"),
    THEMES("Thèmes"),
    PLUS("Plus");

    val titre: String get() = tr(titreFr)

    /** La page affichée directement dans l’onglet, sinon une liste. */
    internal val couche: String?
        get() =
            when (this) {
                FOND -> "BACKGROUND"
                HORLOGE -> "GLANCE"
                ELEMENTS -> "ELEMENTS"
                THEMES -> "THEMES"
                else -> null
            }
}

@Composable
private fun SettingsLine(
    title: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    trailing: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 9.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (icon != null)
            Icon(
                painterResource(icon),
                null,
                Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.primary)
        Text(fr(title), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        trailing()
    }
}

@Composable
internal fun DashToggle(title: String, on: Boolean, change: (Boolean) -> Unit) {
    SettingsLine(title, Modifier.toggleable(on, role = Role.Switch, onValueChange = change)) {
        Switch(checked = on, onCheckedChange = null)
    }
}

@Composable
internal fun Options(
    title: String,
    current: String?,
    choices: List<String>,
    change: (String) -> Unit,
) {
    // Quelques choix courts tiennent sous les yeux : pas besoin d’ouvrir un menu.
    if (current != null && choices.size in 2..3 && choices.all { fr(it).length <= 13 }) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(fr(title), style = MaterialTheme.typography.titleSmall)
                ChoixCourt(choices.map { it to fr(it) }, current, change = change)
            }
        return
    }
    var open by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth()) {
        SettingsLine(title, Modifier.clickable(role = Role.Button) { open = true }) {
            if (current != null)
                Text(
                    fr(current),
                    Modifier.weight(.8f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.End,
                )
            Icon(
                painterResource(R.drawable.action_keyboard_arrow_down),
                null,
                Modifier.size(19.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        DropdownMenu(open, { open = false }, Modifier.widthIn(min = 192.dp)) {
            choices.forEach { option ->
                DropdownMenuItem(
                    text = { Text(fr(option)) },
                    onClick = {
                        change(option)
                        open = false
                    },
                    trailingIcon =
                        if (option == current) {
                            {
                                Icon(
                                    painterResource(R.drawable.rear_ic_check_circle),
                                    null,
                                    Modifier.size(17.dp))
                            }
                        } else null,
                )
            }
        }
    }
}

@Composable
internal fun SettingsDisclosure(
    title: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SettingsLine(
        title,
        Modifier.clickable(role = Role.Button) { expanded = !expanded }
            .semantics { stateDescription = if (expanded) tr("Déplié") else tr("Replié") }) {
            Icon(
                painterResource(
                    if (expanded) R.drawable.action_expand_less
                    else R.drawable.action_keyboard_arrow_down),
                contentDescription = null,
                Modifier.size(20.dp),
            )
        }
    if (expanded) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content)
    }
}

@Composable
internal fun Field(
    s: DashboardStore,
    key: String,
    title: String,
    fallback: String = "",
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        s.value(key, fallback),
        { s.set(key, it) },
        modifier.fillMaxWidth(),
        label = { Text(title) },
        singleLine = true,
    )
}

@Composable
internal fun Section(title: String? = null, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = PanelShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = contourBloc(),
    ) {
        Column(
            Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                if (title != null)
                    Text(
                        fr(title),
                        Modifier.padding(start = 9.dp, top = 4.dp, bottom = 3.dp),
                        style = MaterialTheme.typography.titleMedium)
                content()
            }
    }
}

@Composable
internal fun DashboardEditor(
    modifier: Modifier,
    model: String?,
    demande: OngletArriere?,
    servie: () -> Unit,
    openLegacy: (Feature, Int) -> Unit,
) {
    val context = LocalContext.current
    val s = remember(context) { DashboardStore(context) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val displayOn by
        produceState(WallpaperSettings.isEnabled(context), lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    value = WallpaperSettings.isEnabled(context)
                    delay(500)
                }
            }
        }
    val shizuku by
        produceState(ShizukuState.read(context), lifecycle) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                while (true) {
                    value = ShizukuState.read(context)
                    delay(500)
                }
            }
        }
    var group by rememberSaveable { mutableStateOf<LayerSettings?>(null) }
    var onglet by rememberSaveable { mutableStateOf(demande ?: OngletArriere.FOND) }
    LaunchedEffect(demande) {
        if (demande != null) {
            onglet = demande
            group = null
            servie()
        }
    }
    var previewCards by rememberSaveable { mutableStateOf(false) }
    var previewInbox by rememberSaveable { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf("") }
    var element by rememberSaveable { mutableStateOf("") }
    val nearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    val calendar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var fileKey by rememberSaveable { mutableStateOf("") }
    val file =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null && fileKey.isNotEmpty()) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                    .onSuccess {
                        s.set(fileKey, uri.toString())
                        if (fileKey == "backdrop") applyToWallpaper(context, true)
                    }
            }
        }
    fun fileFor(key: String, type: String) {
        fileKey = key
        file.launch(arrayOf(type))
    }
    if (picking.isNotEmpty()) {
        BackHandler { picking = "" }
        ActionPicker(
            GestureSlot.SINGLE,
            s.action(picking) ?: ActionSpec(ActionKind.NONE),
            { picking = "" },
        ) {
            s.action(picking, it)
            if (picking.startsWith("tile.") && picking !in s.pins())
                s.save("tiles", s.pins() + picking)
            picking = ""
        }
        return
    }
    val selected = group ?: onglet.couche?.let(LayerSettings::valueOf)
    val elementOuvert = selected == LayerSettings.ELEMENTS && element.isNotEmpty()
    BackHandler(group != null || elementOuvert) { if (elementOuvert) element = "" else group = null }
    val previewPage =
        when {
            selected == LayerSettings.GLANCE && previewCards -> Page.HOME
            selected == LayerSettings.LIVE && previewInbox -> Page.INBOX
            selected == LayerSettings.PANELS -> s.pages().firstOrNull() ?: Page.HOME
            else -> selected?.page
        }
    val showAmbient = selected == LayerSettings.AMBIENT && s.flag("Always-on")
    val showShortcuts = selected == LayerSettings.SHORTCUTS
    val previewMode =
        previewPage?.title
            ?: when {
                showAmbient -> fr("Always-on")
                showShortcuts -> tr("Raccourcis")
                else -> fr("Wallpaper")
            }
    val editor: @Composable ColumnScope.() -> Unit = {
        key(selected, onglet) {
            if (group == null && (shizuku != ShizukuState.READY || !displayOn))
                Panel {
                    val pret = shizuku == ShizukuState.READY
                    SettingRow(
                        if (pret) tr("Afficher le fond sur l’écran arrière") else tr("Configurer l’écran arrière"),
                        if (pret) tr("L’écran arrière de Xiaomi est affiché pour l’instant")
                        else tr("Autorisez Shizuku pour utiliser l’écran arrière"),
                        onClick = {
                            if (pret) KeeperService.setWallpaper(context, true) else openLegacy(Feature.WALLPAPER, 0)
                        },
                        icon = R.drawable.rear_ic_tile)
                }
            if (selected == null) {
                DashboardSettingsList(s, onglet, displayOn, shizuku, openLegacy, open = { group = it })
            } else
                when (selected) {
                    LayerSettings.GLANCE -> {
                        GlanceSettings(s, ::fileFor)
                        if (!s.glanceClock())
                            Panel {
                                SettingRow(
                                    tr("Horloge de la galerie"),
                                    onClick = {
                                        openLegacy(Feature.WALLPAPER, R.string.rear_edit_clock)
                                    },
                                    icon = R.drawable.action_alarm)
                            }
                        Section(tr("Cartes d’aperçu")) {
                            OverlayToggle(s, Page.HOME)
                            TextButton({ previewCards = !previewCards }) {
                                Text(
                                    if (previewCards) tr("Aperçu du fond")
                                    else tr("Aperçu des cartes"))
                            }
                            Ordered(
                                s,
                                "cards",
                                DashboardStore.CARD_NAMES,
                                DashboardStore.DEFAULT_CARDS,
                            ) {
                                fr(it)
                            }
                        }
                        Section(tr("Comportement des cartes")) {
                            Options(
                                tr("Taille des cartes"),
                                s.value("size", "Compact"),
                                listOf("Compact", "Expanded"),
                            ) {
                                s.set("size", it)
                            }
                            for (card in s.cards()) {
                                Options(card, null, listOf("Tap action", "Hold action")) { choice ->
                                    picking =
                                        if (choice == "Tap action") "tap.$card" else "hold.$card"
                                }
                            }
                            Button({ nearby.launch(Manifest.permission.BLUETOOTH_CONNECT) }) {
                                Text(tr("Autoriser les infos des accessoires"))
                            }
                            Button({ calendar.launch(Manifest.permission.READ_CALENDAR) }) {
                                Text(tr("Autoriser l’accès à l’agenda"))
                            }
                            DashToggle(
                                tr("Afficher les titres des événements une fois déverrouillé"),
                                s.flag("eventTitles", true),
                            ) {
                                s.set("eventTitles", it)
                            }
                        }
                    }
                    LayerSettings.MUSIC -> {
                        Section(tr("Lecteur")) {
                            OverlayToggle(s, Page.MUSIC)
                            Options(
                                tr("Pochette"),
                                s.value("art", "Cover"),
                                listOf("Cover", "Record"),
                            ) {
                                s.set("art", it)
                            }
                            DashToggle(tr("Paroles synchronisées via LRCLIB"), s.flag("lyrics")) {
                                s.set("lyrics", it)
                            }
                            Text(
                                tr("La recherche de paroles envoie le titre, l’artiste et l’album à LRCLIB."),
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                        Section {
                            SettingsDisclosure(tr("Couleurs du lecteur")) {
                                for (key in
                                    listOf(
                                        "Title",
                                        "Artist",
                                        "Transport",
                                        "Progress",
                                        "Volume",
                                        "Lyrics")) colorSetting(s, key)
                            }
                        }
                        Section(tr("Accès")) { MediaAccess(s) }
                    }
                    LayerSettings.LIVE -> {
                        Section {
                            OverlayToggle(s, Page.LIVE)
                            OverlayToggle(s, Page.INBOX)
                            TextButton({ previewInbox = !previewInbox }) {
                                Text(
                                    if (previewInbox) tr("Aperçu des activités")
                                    else tr("Aperçu des notifications"))
                            }
                            DashToggle(
                                tr("Autoriser les curseurs d’appel et d’alarme une fois verrouillé"),
                                s.flag("lockCalls"),
                            ) {
                                s.set("lockCalls", it)
                            }
                            MediaAccess(s)
                            for (key in
                                listOf(
                                    "Calls and alarms",
                                    "Navigation and rides",
                                    "Timers and downloads",
                                    "Keep live page awake",
                                    "Sync dismissals",
                                    "Banners over rear apps",
                                )) DashToggle(
                                key,
                                s.flag(
                                    key,
                                    key != "Keep live page awake" &&
                                        key != "Banners over rear apps",
                                ),
                            ) {
                                s.set(key, it)
                                if (it &&
                                    key == "Banners over rear apps" &&
                                    !Settings.canDrawOverlays(context))
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                            Uri.parse("package:" + context.packageName),
                                        ),
                                    )
                            }
                        }
                    }
                    LayerSettings.CONTROLS ->
                        Section(tr("Actions épinglées")) {
                            OverlayToggle(s, Page.CONTROLS)
                            for (id in s.pins()) {
                                val action = s.action(id) ?: continue
                                key(id) {
                                    SettingsDisclosure(
                                        s.value(
                                            "label.$id",
                                            action.label.ifBlank { action.kind.title })) {
                                            Field(
                                                s,
                                                "label.$id",
                                                tr("Libellé de la tuile"),
                                                action.label.ifBlank { action.kind.title },
                                            )
                                            Options(
                                                tr("Icône"),
                                                s.value("icon.$id", "Automatic"),
                                                listOf(
                                                    "Automatic",
                                                    "Music",
                                                    "Light",
                                                    "Home",
                                                    "Settings"),
                                            ) {
                                                s.set("icon.$id", it)
                                            }
                                            if (lockEligible(action))
                                                DashToggle(
                                                    tr("Disponible une fois verrouillé"),
                                                    s.flag("locked.$id")) {
                                                        s.set("locked.$id", it)
                                                    }
                                            Row {
                                                TextButton({ picking = id }) { Text(tr("Modifier")) }
                                                TextButton({
                                                    s.save("tiles", shift(s.pins(), id, -1))
                                                }) {
                                                    Text(tr("Avancer"))
                                                }
                                                TextButton({ s.save("tiles", s.pins() - id) }) {
                                                    Text(tr("Retirer"))
                                                }
                                            }
                                        }
                                }
                            }

                            if (s.pins().size < 24)
                                Button({ picking = "tile." + java.util.UUID.randomUUID() }) {
                                    Text(tr("Ajouter une action"))
                                }
                        }
                    LayerSettings.APPS -> LauncherSettings(s)
                    LayerSettings.BACKGROUND -> {
                        BackgroundSettings(s, ::fileFor)
                        Section("Wallpaper gallery") {
                            SettingRow(
                                tr("Photos, GIF et rotation"),
                                onClick = {
                                    openLegacy(Feature.WALLPAPER, R.string.rear_edit_images)
                                },
                                icon = R.drawable.rear_ic_image)
                        }
                    }
                    LayerSettings.AMBIENT -> AmbientSettings(s)
                    LayerSettings.SHARED ->
                        Section(tr("Partager vers l’arrière")) {
                            OverlayToggle(s, Page.SHARED)
                            Text(
                                tr("Partagez un texte ou une image depuis n’importe quelle app vers « Épingler à l’arrière ». Recadrez la photo, puis ouvrez « Notes et photos épinglées » à l’arrière."),
                            )
                            DashToggle(tr("Balayer à trois doigts vers le haut pour recadrer"), s.flag("threeFinger")) {
                                s.set("threeFinger", it)
                                io.github.xiaomibutton.remapper.runtime.ButtonAccessibilityService
                                    .connected
                                    ?.refreshFlags()
                                if (it &&
                                    io.github.xiaomibutton.remapper.runtime
                                        .ButtonAccessibilityService
                                        .connected == null)
                                    context.startActivity(
                                        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
                                    )
                            }
                            Text(
                                tr("L’exploration tactile d’Android change le fonctionnement des appuis et des gestes tant que ce raccourci est actif. Vous pouvez aussi attribuer « Recadrer l’écran avant vers l’arrière » au bouton IA."),
                                style = MaterialTheme.typography.bodySmall,
                            )
                            Options(
                                tr("Taille des notes"),
                                s.value("noteSize", "Medium"),
                                listOf("Small", "Medium", "Large"),
                            ) {
                                s.set("noteSize", it)
                            }
                            TextButton(
                                {
                                    context.startActivity(
                                        Intent(context, PinActivity::class.java),
                                    )
                                },
                            ) {
                                Text(tr("Écrire une note ou choisir une photo"))
                            }
                        }
                    LayerSettings.CONNECTIONS -> {
                        Panel { OverlayToggle(s, Page.CONNECTIONS) }
                        ConnectionSettings(s, ::fileFor)
                    }
                    LayerSettings.PROFILES -> ProfileSettings(s)
                    LayerSettings.ELEMENTS -> ReglagesElements(s, element) { element = it }
                    LayerSettings.PANELS -> ReglagesPanneaux(s)
                    LayerSettings.THEMES -> ReglagesThemes(s)
                    LayerSettings.SHORTCUTS ->
                        Section(tr("Raccourcis des panneaux")) {
                            Text(
                                tr("Choisissez ce qui s’ouvre depuis le bouton des panneaux. Le fond d’écran reste visible."))
                            Ordered(
                                s,
                                "pages",
                                Page.entries.map { it.name },
                                s.pages().map { it.name },
                            ) {
                                Page.valueOf(it).title
                            }
                        }
                }
        }
    }
    Column(modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Headline(tr("Écran arrière")) }
            Text(
                tr("Aperçu · {0}", previewMode),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f)) {
            val preview: @Composable (Modifier) -> Unit = { bounds ->
                DashboardPreview(
                    s,
                    previewPage,
                    showAmbient,
                    showShortcuts,
                    chooseWallpaper = { openLegacy(Feature.WALLPAPER, R.string.rear_edit_images) },
                    modifier = bounds,
                    deplacer =
                        if (selected == LayerSettings.ELEMENTS && element.isNotEmpty()) {
                            { dx, dy ->
                                s.changerElement(element) {
                                    it.copy(x = (it.x + dx).coerceIn(0f, 100f), y = (it.y + dy).coerceIn(0f, 100f))
                                }
                            }
                        } else null,
                )
            }
            if (maxWidth >= 500.dp && maxWidth > maxHeight) {
                val previewHeight = maxHeight
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    preview(Modifier.weight(1f, fill = false).heightIn(max = previewHeight))
                    SettingsSheet(
                        group, onglet, { onglet = it }, Modifier.weight(1f).fillMaxHeight(), { group = null }, editor)
                }
            } else {
                val previewHeight = maxHeight * .36f
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    preview(Modifier.widthIn(max = 430.dp).heightIn(max = previewHeight))
                    SettingsSheet(
                        group,
                        onglet,
                        { onglet = it },
                        Modifier.fillMaxWidth().weight(1f),
                        { group = null },
                        editor,
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingsSheet(
    ouvert: LayerSettings?,
    onglet: OngletArriere,
    choisir: (OngletArriere) -> Unit,
    modifier: Modifier,
    close: () -> Unit,
    editor: @Composable ColumnScope.() -> Unit,
) {
    val c = MaterialTheme.colorScheme
    Column(modifier) {
        if (ouvert != null)
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(close) {
                    Icon(painterResource(R.drawable.action_arrow_back), tr("Retour à « {0} »", onglet.titre))
                }
                Text(ouvert.title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            }
        else
            Row(
                Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .selectableGroup()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    OngletArriere.entries.forEach { o ->
                        val pris = o == onglet
                        Box(
                            Modifier.heightIn(min = 42.dp)
                                .clip(TileShape)
                                .background(if (pris) c.primary else c.surfaceContainer)
                                .selectable(pris, role = Role.Tab) { choisir(o) }
                                .padding(horizontal = 15.dp),
                            contentAlignment = Alignment.Center) {
                                Text(
                                    o.titre,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (pris) c.onPrimary else c.onSurfaceVariant)
                            }
                    }
                }
        key(ouvert, onglet) {
            Column(
                Modifier.fillMaxWidth()
                    .weight(1f)
                    .clip(PanelShape)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                content = editor)
        }
    }
}

@Composable
private fun DashboardSettingsList(
    s: DashboardStore,
    onglet: OngletArriere,
    displayOn: Boolean,
    shizuku: ShizukuState,
    openLegacy: (Feature, Int) -> Unit,
    open: (LayerSettings) -> Unit,
) {
    val context = s.context
    val ready = shizuku == ShizukuState.READY
    val allowHandoffAlerts =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    fun askHandoffAlerts(feature: FeatureSettings) {
        if (listOf(CameraSettings, MirrorSettings).any { it.askedNotifications(context) }) return
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED)
            return
        feature.setAskedNotifications(context)
        allowHandoffAlerts.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    // Native editors write separate preference files. Read them again on returning from an editor.
    var native by remember { mutableStateOf(readNativeLayers(s)) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (true) {
                native = readNativeLayers(s)
                delay(500)
            }
        }
    }
    if (onglet == OngletArriere.PLUS) {
    GroupTitle(tr("Sur le fond d’écran"))
    Panel {
        FeatureRow(
            tr("Bannières de notification"),
            R.drawable.rear_ic_notifications,
            native.notifications,
            { openLegacy(Feature.NOTIFICATIONS, 0) }) { on ->
                NotificationSettings.setEnabled(context, on)
                RearNotificationListener.switched(context, on)
                RearHostActivity.notificationsChanged()
                if (on && !NotificationAccess.isGranted(context) && ready) {
                    NotificationAccess.grant(context) { granted ->
                        if (granted && NotificationSettings.isEnabled(context))
                            RearNotificationListener.switched(context, true)
                        else if (!granted && NotificationSettings.isEnabled(context))
                            openLegacy(Feature.NOTIFICATIONS, R.string.rear_edit_delivery)
                    }
                }
                applyToWallpaper(context, on)
                native = readNativeLayers(s)
            }
        RowDivider()
        FeatureRow(
            tr("Animation de charge"),
            R.drawable.rear_ic_battery_charging,
            native.charging,
            { openLegacy(Feature.BATTERY, 0) }) { on ->
                BatterySettings.setEnabled(context, on)
                applyToWallpaper(context, on && !BatterySettings.overXiaomi(context))
                KeeperService.start(context, KeeperService.ACTION_UPDATE)
                RearHostActivity.chargingChanged()
                native = readNativeLayers(s)
            }
        RowDivider()
        FeatureRow(
            tr("Anneaux des caméras"),
            R.drawable.action_brightness_auto,
            s.flag("lensRings"),
            { open(LayerSettings.CONNECTIONS) }) { on ->
                s.set("lensRings", on)
                applyToWallpaper(context, on)
            }
    }
    }
    if (onglet == OngletArriere.PANNEAUX) {
    Panel { LayerRow(LayerSettings.PANELS, tr("Couleur, transparence et bouton d’ouverture"), open) }
    GroupTitle(tr("Contenu des panneaux"))
    Panel {
        val settings =
            listOf(
                Page.HOME to LayerSettings.GLANCE,
                Page.MUSIC to LayerSettings.MUSIC,
                Page.LIVE to LayerSettings.LIVE,
                Page.INBOX to LayerSettings.LIVE,
                Page.CONTROLS to LayerSettings.CONTROLS,
                Page.APPS to LayerSettings.APPS,
                Page.SHARED to LayerSettings.SHARED,
                Page.CONNECTIONS to LayerSettings.CONNECTIONS,
            )
        for ((page, layer) in settings) {
            FeatureRow(page.title, page.icon, page in s.pages(), { open(layer) }) { on ->
                s.showPage(page, on)
                applyToWallpaper(context, on)
            }
            RowDivider()
        }
        FeatureRow(
            tr("Balayage vers l’appareil photo"),
            R.drawable.rear_ic_camera,
            native.camera,
            { openLegacy(Feature.CAMERA, 0) }) { on ->
                CameraSettings.setEnabled(context, on)
                RearHostActivity.swipesChanged()
                applyToWallpaper(context, on)
                if (on) askHandoffAlerts(CameraSettings)
                native = readNativeLayers(s)
            }
        RowDivider()
        FeatureRow(
            tr("Tuile Quick Switch"),
            R.drawable.rear_ic_swap,
            native.mirror,
            { openLegacy(Feature.MIRROR, 0) }) { on ->
                MirrorSettings.setEnabled(context, on)
                KeeperService.start(context, KeeperService.ACTION_UPDATE)
                QuickSwitchTile.requestUpdate(context)
                if (on) askHandoffAlerts(MirrorSettings)
                native = readNativeLayers(s)
            }
        RowDivider()
        LayerRow(LayerSettings.SHORTCUTS, tr("Choisir l’ordre ou ajouter le jardin"), open)
    }
    }
    if (onglet == OngletArriere.PLUS) {
    GroupTitle(tr("Comportement de l’écran"))
    Panel {
        FeatureRow(
            "Always-on",
            LayerSettings.AMBIENT.icon,
            s.flag("Always-on"),
            { open(LayerSettings.AMBIENT) }) { on ->
                s.set("Always-on", on)
                applyToWallpaper(context, on)
            }
        RowDivider()
        FeatureRow(
            "Pocket mode",
            R.drawable.action_smartphone,
            s.pocketMode(),
            { open(LayerSettings.AMBIENT) }) { on ->
                s.set("Pocket mode", on)
                applyToWallpaper(context, on)
            }
        RowDivider()
        LayerRow(LayerSettings.PROFILES, null, open)
        RowDivider()
        SettingRow(
            tr("Durées et configuration"),
            tr("Réveil, horaires et reprise"),
            { openLegacy(Feature.WALLPAPER, R.string.rear_edit_routine) },
            icon = R.drawable.action_settings)
        if (displayOn) {
            RowDivider()
            SettingRow(
                tr("Rétablir l’écran arrière de Xiaomi"),
                onClick = {
                    KeeperService.setWallpaper(context, false)
                },
                icon = R.drawable.action_replay)
        }
    }
    }
}

private data class NativeLayers(
    val clock: Boolean,
    val notifications: Boolean,
    val charging: Boolean,
    val camera: Boolean,
    val mirror: Boolean,
)

private fun readNativeLayers(s: DashboardStore) =
    NativeLayers(
        WallpaperSettings.showClock(s.context),
        NotificationSettings.isEnabled(s.context),
        BatterySettings.isEnabled(s.context),
        CameraSettings.isEnabled(s.context),
        MirrorSettings.isEnabled(s.context),
    )

internal fun applyToWallpaper(context: android.content.Context, enabled: Boolean) {
    if (enabled &&
        !WallpaperSettings.isEnabled(context) &&
        ShizukuState.read(context) == ShizukuState.READY)
        KeeperService.setWallpaper(context, true)
}

@Composable
private fun FeatureRow(
    title: String,
    icon: Int,
    on: Boolean,
    settings: () -> Unit,
    change: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(start = 5.dp, end = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SettingsLine(
            title,
            Modifier.weight(1f)
                .clickable(
                    role = Role.Button, onClickLabel = tr("Configurer : {0}", fr(title)), onClick = settings),
            icon,
        ) {
            LineIcon(Mark.NEXT, Modifier.size(14.dp), MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Box(
            Modifier.minimumInteractiveComponentSize()
                .toggleable(value = on, role = Role.Switch, onValueChange = change)
                .semantics { contentDescription = fr(title) },
            contentAlignment = Alignment.Center,
        ) {
            Switch(checked = on, onCheckedChange = null)
        }
    }
}

@Composable
private fun LayerRow(layer: LayerSettings, summary: String?, open: (LayerSettings) -> Unit) {
    SettingRow(layer.title, summary?.let(::fr), { open(layer) }, icon = layer.icon)
}

@Composable
internal fun OverlayToggle(s: DashboardStore, page: Page) {
    val title =
        if (page == Page.APPS) tr("Afficher les apps épinglées dans les panneaux")
        else tr("Afficher dans les panneaux : {0}", page.title.lowercase())
    DashToggle(title, page in s.pages()) { on ->
        s.showPage(page, on)
        applyToWallpaper(s.context, on)
    }
}

@Composable
private fun MediaAccess(s: DashboardStore) {
    Button({ s.context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }) {
        Text(tr("Autoriser les médias et les cartes"))
    }
    Text(
        tr("Choisissez « TennoDuo : médias et notifications »."), style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun ReglagesPanneaux(s: DashboardStore) {
    Section(tr("Panneaux")) {
        colorSetting(s, "Panneau", title = tr("Couleur du panneau"))
        Curseur(s, "feuilleOpacite", tr("Opacité du panneau"), 100f, 20f..100f, " %")
        Curseur(s, "feuilleArrondi", tr("Arrondi"), 26f, 0f..48f)
        Curseur(s, "feuilleLargeur", tr("Largeur maximale"), 440f, 220f..600f)
        Curseur(s, "feuilleHauteur", tr("Hauteur maximale"), 88f, 40f..100f, " %")
        Options(tr("Position"), s.value("feuillePlace", "En bas"), listOf("En bas", "Au centre", "En haut")) {
            s.set("feuillePlace", it)
        }
        Options(tr("Finition des cartes"), s.value("finish", "Flat"), listOf("Flat", "Glass")) { s.set("finish", it) }
    }
    Section(tr("Bouton des panneaux")) {
        Options(tr("Emplacement"), s.value("boutonPlace", "Bas droite"), PLACES_BOUTON.keys.toList()) { s.set("boutonPlace", it) }
        Curseur(s, "boutonTaille", tr("Taille"), 48f, 32f..72f)
        Curseur(s, "boutonOpacite", tr("Opacité"), 100f, 10f..100f, " %")
        colorSetting(s, "Bouton", title = tr("Couleur du bouton"))
    }
}

internal fun <T> shift(items: List<T>, item: T, by: Int): List<T> {
    val index = items.indexOf(item)
    if (index < 0 || index + by !in items.indices) return items
    return items.toMutableList().apply {
        removeAt(index)
        add(index + by, item)
    }
}

@Composable
private fun Ordered(
    s: DashboardStore,
    key: String,
    choices: List<String>,
    defaults: List<String>,
    label: (String) -> String,
) {
    val current = s.strings(key, defaults).filter { it in choices }.distinct()
    (current + choices).distinct().forEach { item ->
        Row(Modifier.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(
                item in current,
                { checked ->
                    s.save(key, if (checked) current + item else current - item)
                    if (key == "pages") applyToWallpaper(s.context, checked)
                },
            )
            Text(label(item), Modifier.weight(1f))
            if (item in current)
                IconButton(
                    { s.save(key, shift(current, item, -1)) },
                    enabled = current.first() != item,
                ) {
                    Icon(
                        painterResource(R.drawable.action_expand_less),
                        tr("Avancer {0}", label(item)))
                }
        }
    }
}

@Composable
internal fun colorSetting(s: DashboardStore, key: String, title: String = key) {
    Options(
        title,
        s.value("color.$key", "Theme"),
        listOf("Theme", "Terracotta", "Apricot", "Sage", "Ivory", "Charcoal", "Custom"),
    ) {
        s.set("color.$key", it)
    }
    if (s.value("color.$key") == "Custom")
        LigneCouleur(tr("Couleur choisie"), couleurDe(s.value("hex.$key", "#A64E32"))) { s.set("hex.$key", it.hexa()) }
}

@Composable
internal fun ink(s: DashboardStore, key: String, fallback: Color): Color =
    when (s.value("color.$key")) {
        "Terracotta" -> Color(0xffc86746)
        "Apricot" -> Color(0xffffb38c)
        "Sage" -> Color(0xff799879)
        "Custom" ->
            runCatching { Color(android.graphics.Color.parseColor(s.value("hex.$key", "#A64E32"))) }
                .getOrDefault(fallback)
        "Ivory" -> Color(0xfffff3e5)
        "Charcoal" -> Color(0xff302a26)
        else -> fallback
    }
