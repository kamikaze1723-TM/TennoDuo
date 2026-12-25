package io.github.xiaomibutton.remapper

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException

enum class ActionKind(private val titleFr: String) {
    NONE("Aucune action"), CAMERA("Ouvrir l’appareil photo"), FLASHLIGHT("Basculer la lampe torche"), APP("Ouvrir une application"),
    SHORTCUT("Lancer un raccourci"), QUICK_TILE("Tuile du centre de contrôle"), SILENT("Basculer le mode silencieux"), DND("Basculer Ne pas déranger"),
    URL("Ouvrir un site web"), INTENT("Lancer un intent Android"), SHELL("Exécuter une commande shell"),
    SETTINGS("Ouvrir un paramètre système"), CATALOG("Action du bouton"), SEQUENCE("Suite d’actions");

    val title: String get() = tr(titleFr)
}

data class ActionSpec(val kind: ActionKind, val value: String = "", val extra: String = "", val label: String = "")

enum class GestureSlot(private val titleFr: String) {
    SINGLE("Appui simple"), DOUBLE("Double appui"), LONG("Appui long"), TRIPLE("Triple appui");

    val title: String get() = tr(titleFr)
}

data class AppConfig(
    val enabled: Boolean = false,
    val single: ActionSpec = ActionSpec(ActionKind.CAMERA),
    val double: ActionSpec = ActionSpec(ActionKind.NONE),
    val longPress: ActionSpec = ActionSpec(ActionKind.NONE),
    val triple: ActionSpec = ActionSpec(ActionKind.NONE),
    val doubleMs: Int = 300,
    val longMs: Int = 600,
    val debounceMs: Int = 25,
    val haptics: Boolean = false,
    val showDiagnostics: Boolean = false,
    val conditions: Map<GestureSlot, TriggerCondition> = emptyMap(),
    val profiles: Map<String, Map<GestureSlot, ActionSpec>> = emptyMap(),
    val keepOriginalAction: Boolean = false,
) {
    fun action(slot: GestureSlot) = when (slot) {
        GestureSlot.SINGLE -> single
        GestureSlot.DOUBLE -> double
        GestureSlot.LONG -> longPress
        GestureSlot.TRIPLE -> triple
    }

    fun withAction(slot: GestureSlot, action: ActionSpec) = when (slot) {
        GestureSlot.SINGLE -> copy(single = action)
        GestureSlot.DOUBLE -> copy(double = action)
        GestureSlot.LONG -> copy(longPress = action)
        GestureSlot.TRIPLE -> copy(triple = action)
    }

    fun withProfileAction(pkg: String, slot: GestureSlot, action: ActionSpec?) =
        copy(profiles = profiles + (pkg to profiles.getValue(pkg).let { entries ->
            if (action == null) entries - slot else entries + (slot to action)
        }))
}

/** Shared application-scoped instance. Only the normal application process accesses this file. */
private val Context.settingsDataStore by preferencesDataStore(
    name = "remapper",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() }
)

class ConfigStore(context: Context) {
    private val store = context.applicationContext.settingsDataStore
    private val key = stringPreferencesKey("config_v1")
    val config: Flow<AppConfig> = store.data.map { preferences -> read(preferences[key]) }.catch { error ->
        if (error is IOException) emit(AppConfig()) else throw error
    }

    suspend fun update(transform: (AppConfig) -> AppConfig) {
        store.edit { preferences -> preferences[key] = ConfigJson.encode(transform(read(preferences[key]))) }
    }

    suspend fun reset() {
        store.edit { preferences ->
            preferences.clear()
            preferences[key] = ConfigJson.encode(AppConfig())
        }
    }

    private fun read(raw: String?): AppConfig =
        raw?.let { runCatching { ConfigJson.decode(it) }.getOrNull() } ?: AppConfig()
}

object ConfigJson {
    const val MAX_BYTES = 64 * 1024
    const val MAX_PROFILES = 12
    val doubleRange = 0..800
    val longRange = 0..1800
    val debounceRange = 0..75

    fun encode(config: AppConfig, export: Boolean = false): String {
        val actions = JSONObject()
        GestureSlot.entries.forEach { slot ->
            val action = config.action(slot)
            actions.put(slot.name, encodeActionSpec(action))
        }
        return JSONObject().apply {
            put("format", "xiaomi-ai-button-remapper")
            put("version", 1)
            if (!export) put("enabled", config.enabled)
            put("actions", actions)
            put("doubleMs", config.doubleMs)
            put("longMs", config.longMs)
            put("debounceMs", config.debounceMs)
            put("haptics", config.haptics)
            if (!export && config.showDiagnostics) put("showDiagnostics", true)
            if (config.keepOriginalAction) put("keepOriginalAction", true)
            if (config.conditions.isNotEmpty()) put("conditions", JSONObject().apply {
                config.conditions.forEach { (slot, condition) -> put(slot.name, condition.name) }
            })
            if (config.profiles.isNotEmpty()) put("profiles", JSONObject().apply {
                require(config.profiles.size <= MAX_PROFILES) { tr("Trop de profils d’app") }
                config.profiles.forEach { (pkg, overrides) ->
                    validatePackage(pkg)
                    put(pkg, JSONObject().apply {
                        overrides.forEach { (slot, spec) -> put(slot.name, encodeActionSpec(spec)) }
                    })
                }
            })
        }.toString(2).also {
            require(it.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { tr("La configuration dépasse 64 Kio") }
        }
    }

    fun decode(raw: String, imported: Boolean = false): AppConfig {
        require(raw.toByteArray(Charsets.UTF_8).size <= MAX_BYTES) { tr("La configuration dépasse 64 Kio") }
        val parser = JSONTokener(raw)
        val obj = parser.nextValue() as? JSONObject ?: error(tr("Un objet de configuration JSON est attendu"))
        require(parser.nextClean() == 0.toChar()) { tr("Contenu inattendu après la configuration") }
        require(obj.get("format") == "xiaomi-ai-button-remapper" && obj.get("version") == 1) {
            tr("Format ou version de configuration non pris en charge")
        }
        fun intIn(key: String, range: IntRange): Int = (obj.get(key) as? Int ?: error(tr("Délai invalide pour ") + key)).also {
            require(it in range) { tr("Délai invalide pour ") + key }
        }
        var config = AppConfig(
            enabled = !imported && obj.optBoolean("enabled", false),
            doubleMs = intIn("doubleMs", doubleRange),
            longMs = intIn("longMs", longRange),
            debounceMs = intIn("debounceMs", debounceRange),
            haptics = obj.get("haptics") as? Boolean ?: error(tr("Réglage de vibration invalide")),
            showDiagnostics = !imported && obj.optBoolean("showDiagnostics", false),
            keepOriginalAction = obj.optBoolean("keepOriginalAction", false),
        )
        val actions = obj.getJSONObject("actions")
        for (slot in GestureSlot.entries) {
            val item = actions.getJSONObject(slot.name)
            val action = decodeActionSpec(item)
            validateAction(action)
            config = config.withAction(slot, action)
        }
        val conditions = if (!obj.has("conditions")) emptyMap() else with(obj.getJSONObject("conditions")) {
            keys().asSequence().associate { key -> GestureSlot.valueOf(key) to TriggerCondition.valueOf(getString(key)) }
        }
        val profiles = if (!obj.has("profiles")) emptyMap() else with(obj.getJSONObject("profiles")) {
            require(length() <= MAX_PROFILES) { tr("Trop de profils d’app") }
            keys().asSequence().associateWith { pkg ->
                validatePackage(pkg)
                with(getJSONObject(pkg)) {
                    keys().asSequence().associate { key ->
                        val action = decodeActionSpec(getJSONObject(key)).also(::validateAction)
                        GestureSlot.valueOf(key) to action
                    }
                }
            }
        }
        return config.copy(conditions = conditions, profiles = profiles)
    }
}

