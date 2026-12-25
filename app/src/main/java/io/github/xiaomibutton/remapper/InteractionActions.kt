package io.github.xiaomibutton.remapper

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.InputMethod.AccessibilityInputConnection
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Path
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.text.InputType
import android.view.Display
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import androidx.annotation.RequiresApi
import io.github.xiaomibutton.remapper.runtime.ButtonAccessibilityService
import io.github.xiaomibutton.remapper.runtime.UiActions
import java.text.BreakIterator
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

internal object InteractionActions {
    private val INPUT get() = tr("Saisie et gestes")
    private val KEYBOARD get() = tr("Clavier")
    private val EDITOR get() = tr("Android 13+, Accessibilité et un champ de texte actif")
    private val SERVICE get() = tr("Service d’accessibilité activé")
    private val cursor = listOf("Left", "Right", "Up", "Down", "Previous word", "Next word",
        "Line start", "Line end", "Document start", "Document end")
    private val imeActions = listOf("Current editor action", "Go", "Search", "Send", "Next", "Done", "Previous")
    // Les valeurs anglaises restent celles des configurations enregistrées ; seul l’affichage est traduit.
    private val libelles by ParLangue { mapOf("Left" to tr("Gauche"), "Right" to tr("Droite"), "Up" to tr("Haut"), "Down" to tr("Bas"),
        "Previous word" to tr("Mot précédent"), "Next word" to tr("Mot suivant"), "Line start" to tr("Début de ligne"),
        "Line end" to tr("Fin de ligne"), "Document start" to tr("Début du document"), "Document end" to tr("Fin du document"),
        "Current editor action" to tr("Action actuelle du champ"), "Go" to tr("Aller"), "Search" to tr("Rechercher"),
        "Send" to tr("Envoyer"), "Next" to tr("Suivant"), "Done" to tr("Terminé"), "Previous" to tr("Précédent")) }
    private fun choices(labels: List<String>) = labels.map { it to (libelles[it] ?: it) }
    val actions by ParLangue { listOf(
        CatalogAction("input.key_code", tr("Envoyer un code de touche au champ"), INPUT, ActionParameter.NUMBER, EDITOR,
            hint = tr("Code KeyEvent d’Android, par exemple 66 pour Entrée")),
        CatalogAction("input.key_event", tr("Envoyer une touche avec modificateurs"), INPUT, ActionParameter.TEXT, EDITOR,
            hint = tr("Nom de touche Android avec modificateurs facultatifs, par exemple CTRL+SHIFT+KEYCODE_Z")),
        CatalogAction("input.text", tr("Saisir du texte"), INPUT, ActionParameter.TEXT, EDITOR, hint = tr("Texte à insérer dans le champ actif")),
        CatalogAction("input.tap", tr("Toucher l’écran"), INPUT, ActionParameter.POINT, SERVICE, hint = tr("x,y en pourcentage de l’écran, ex. 50,50. Durée facultative en ms à la fin.")),
        CatalogAction("input.swipe", tr("Balayer l’écran"), INPUT, ActionParameter.POINT, SERVICE, hint = tr("x1,y1,x2,y2 en pourcentage, ex. 20,80,80,20. Durée facultative en ms à la fin.")),
        CatalogAction("input.pinch", tr("Pincer l’écran"), INPUT, ActionParameter.POINT, SERVICE, hint = tr("centreX,centreY,rayonDépart,rayonFin en pourcentage, ex. 50,50,5,30. Durée facultative en ms.")),
        CatalogAction("input.cut", tr("Couper le texte sélectionné"), INPUT, requirement = EDITOR),
        CatalogAction("input.copy", tr("Copier le texte sélectionné"), INPUT, requirement = EDITOR),
        CatalogAction("input.paste", tr("Coller dans le champ"), INPUT, requirement = EDITOR),
        CatalogAction("input.select_all", tr("Sélectionner tout le texte"), INPUT, requirement = EDITOR),
        CatalogAction("input.select_word", tr("Sélectionner le mot sous le curseur"), INPUT, requirement = EDITOR),
        CatalogAction("input.cursor", tr("Déplacer le curseur"), INPUT, ActionParameter.CHOICE, EDITOR, choices(cursor)),
        CatalogAction("input.consume", tr("Absorber ce geste sans action"), INPUT),
        CatalogAction("keyboard.ime_action", tr("Exécuter l’action du champ"), KEYBOARD, ActionParameter.CHOICE, EDITOR, choices(imeActions)),
        CatalogAction("keyboard.show", tr("Afficher le clavier pendant la saisie"), KEYBOARD, requirement = SERVICE),
        CatalogAction("keyboard.hide", tr("Masquer le clavier"), KEYBOARD, requirement = SERVICE),
        CatalogAction("keyboard.toggle", tr("Basculer l’affichage du clavier"), KEYBOARD, requirement = SERVICE),
        CatalogAction("keyboard.picker", tr("Afficher le sélecteur de clavier"), KEYBOARD, requirement = tr("Sélecteur de clavier Android")),
        CatalogAction("keyboard.switch", tr("Changer de clavier"), KEYBOARD, ActionParameter.TEXT, SERVICE,
            hint = tr("Identifiant d’un clavier activé, ex. com.example.keyboard/.InputService")),
        CatalogAction("keyboard.cycle", tr("Alterner les claviers activés"), KEYBOARD, requirement = SERVICE),
        KeyMapInterop.action("keyboard.cycle_language", tr("Changer la langue du clavier"), KEYBOARD),
        CatalogAction("input.element", tr("Interagir avec un élément d’une app"), INPUT, ActionParameter.TEXT, UiActions.REQUIREMENT,
            hint = """{"package":"com.example.app","id":"com.example.app:id/next","action":"click"} · Choose id or exact text and click, long_click, focus, select, scroll_forward or scroll_backward."""),
        TalkBackActions.entry,
    ) }

    fun enabledImeChoices(context: Context): List<Pair<String, String>> {
        val ime = context.getSystemService(InputMethodManager::class.java) ?: return emptyList()
        return ime.enabledInputMethodList.map { it.id to it.loadLabel(context.packageManager).toString() }
    }

    private fun pointArgs(id: String, raw: String): Pair<List<Float>, Long> {
        val n = if (id == "input.tap") 2 else 4
        val parts = raw.split(',').map(String::trim)
        require(parts.size == n || parts.size == n + 1) { tr("Saisissez {0} pourcentages séparés par des virgules et une durée facultative", n) }
        val points = parts.take(n).map { it.toFloatOrNull()?.takeIf { f -> f.isFinite() && f in 0f..100f }
            ?: throw IllegalArgumentException(tr("Les coordonnées doivent être comprises entre 0 et 100")) }
        val duration = if (parts.size == n) (if (n == 2) 70L else 400L) else
            parts.last().toLongOrNull()?.takeIf { it in 30..2000 } ?: throw IllegalArgumentException(tr("La durée doit être de 30 à 2000 ms"))
        if (id == "input.pinch") require(points[2] != points[3] && points[2] > 0 && points[3] > 0) {
            tr("Utilisez deux rayons différents et positifs")
        }
        return points to duration
    }

    private fun keyPair(raw: String): Pair<Int, Int> {
        val parts = raw.uppercase().split('+').map(String::trim)
        val name = parts.last()
        val code = name.toIntOrNull() ?: KeyEvent.keyCodeFromString(if (name.startsWith("KEYCODE_")) name else "KEYCODE_$name")
        require(code in 1..KeyEvent.getMaxKeyCode()) { tr("Choisissez un code KeyEvent reconnu par Android") }
        val meta = parts.dropLast(1).fold(0) { bits, modifier -> bits or when (modifier) {
            "CTRL" -> KeyEvent.META_CTRL_ON
            "ALT" -> KeyEvent.META_ALT_ON
            "SHIFT" -> KeyEvent.META_SHIFT_ON
            "META" -> KeyEvent.META_META_ON
            else -> throw IllegalArgumentException(tr("Les modificateurs possibles sont CTRL, ALT, SHIFT et META"))
        } }
        return code to meta
    }

    fun validate(id: String, value: String) {
        when (id) {
            "input.element" -> UiActions.validateElement(value)
            "input.tap", "input.swipe", "input.pinch" -> pointArgs(id, value)
            "input.key_event", "input.key_code" -> keyPair(value)
            "keyboard.switch" -> require(android.content.ComponentName.unflattenFromString(value) != null) { tr("Saisissez l’identifiant d’un clavier activé") }
        }
    }

    suspend fun execute(context: Context, id: String, value: String): String {
        if (id == "input.consume") return tr("Geste absorbé")
        val locked = context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
        val awake = context.getSystemService(PowerManager::class.java)?.isInteractive == true
        check(!locked && awake) { tr("Déverrouillez l’écran pour cette interaction") }
        if (id == "input.element") return UiActions.interact(value)
        if (id == "input.talkback") return TalkBackActions.perform(context, value)
        if (id == "keyboard.cycle_language") return KeyMapInterop.trigger(context, value)
        val ime = checkNotNull(context.getSystemService(InputMethodManager::class.java))
        if (id == "keyboard.picker") {
            ime.showInputMethodPicker()
            return tr("Sélecteur de clavier demandé")
        }
        val service =
            checkNotNull(ButtonAccessibilityService.connected) {
                tr("Activez TennoDuo dans les paramètres d’accessibilité")
            }
        return when (id) {
            "input.tap", "input.swipe", "input.pinch" -> gesture(service, id, value)
            "keyboard.show", "keyboard.hide", "keyboard.toggle" -> {
                val control = service.softKeyboardController
                val hide = id == "keyboard.hide" || (id == "keyboard.toggle" && control.showMode != AccessibilityService.SHOW_MODE_HIDDEN)
                check(control.setShowMode(if (hide) AccessibilityService.SHOW_MODE_HIDDEN else AccessibilityService.SHOW_MODE_IGNORE_HARD_KEYBOARD)) {
                    tr("Android a refusé le changement d’affichage du clavier")
                }
                if (hide) tr("Clavier masqué") else tr("Clavier autorisé pour les champs actifs")
            }
            "keyboard.switch", "keyboard.cycle" -> {
                val installed = enabledImeChoices(context)
                check(installed.isNotEmpty()) { tr("Aucun clavier activé n’est disponible") }
                val next = if (id == "keyboard.switch") installed.firstOrNull { it.first == value }
                    ?: error(tr("Activez le clavier choisi dans les paramètres Android")) else {
                    val current = Settings.Secure.getString(context.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
                    installed[(installed.indexOfFirst { it.first == current } + 1) % installed.size]
                }
                check(service.softKeyboardController.switchToInputMethod(next.first)) { tr("Android a refusé ce changement de clavier") }
                tr("Clavier changé pour {0}", next.second)
            }
            else -> {
                if (Build.VERSION.SDK_INT < 33) error(tr("Les actions de champ nécessitent Android 13 ou plus récent"))
                edit(service, id, value)
            }
        }
    }

    @Suppress("DEPRECATION")
    private suspend fun gesture(service: AccessibilityService, id: String, raw: String): String {
        val (points, duration) = pointArgs(id, raw)
        val display = service.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY)
            ?: error(tr("Écran principal indisponible"))
        val size = Point().also(display::getRealSize)
        check(size.x > 1 && size.y > 1)
        fun x(i: Int) = points[i] / 100f * (size.x - 1)
        fun y(i: Int) = points[i] / 100f * (size.y - 1)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) =
            Path().apply {
                moveTo(x1, y1)
                lineTo(x2, y2)
            }
        val strokes = GestureDescription.Builder()
        fun add(path: Path) { strokes.addStroke(GestureDescription.StrokeDescription(path, 0, duration)) }
        when (id) {
            "input.tap" -> add(Path().apply { moveTo(x(0), y(1)) })
            "input.swipe" -> add(line(x(0), y(1), x(2), y(3)))
            else -> {
                val unit = minOf(size.x - 1, size.y - 1) / 100f
                val center = x(0)
                val r1 = unit * points[2]
                val r2 = unit * points[3]
                val max = maxOf(r1, r2)
                require(center - max >= 0 && center + max <= size.x - 1) { tr("Le pincement dépasserait le bord de l’écran") }
                add(line(center - r1, y(1), center - r2, y(1)))
                add(line(center + r1, y(1), center + r2, y(1)))
            }
        }
        val completed = withTimeoutOrNull(duration + 2000) {
            suspendCancellableCoroutine<Boolean> { result ->
                val callback = object : AccessibilityService.GestureResultCallback() {
                    override fun onCompleted(gesture: GestureDescription) { if (result.isActive) result.resume(true) }
                    override fun onCancelled(gesture: GestureDescription) { if (result.isActive) result.resume(false) }
                }
                if (!service.dispatchGesture(strokes.build(), callback, null) && result.isActive) result.resume(false)
            }
        }
        check(completed == true) { tr("Geste annulé ou indisponible") }
        return tr("Geste tactile effectué")
    }

    @RequiresApi(33)
    private suspend fun edit(service: ButtonAccessibilityService, id: String, value: String): String {
        service.requestEditor(true)
        try {
            val editor = withTimeoutOrNull(1500) {
                var ready: Pair<AccessibilityInputConnection, EditorInfo>? = null
                while (ready == null) {
                    val method = service.inputMethod
                    val connection = method?.currentInputConnection
                    val info = method?.currentInputEditorInfo
                    if (connection != null && info != null) ready = connection to info else delay(40)
                }
                ready
            } ?: error(tr("Sélectionnez d’abord un champ de texte"))
            val (connection, info) = editor
            when (id) {
                "input.text" -> connection.commitText(value, 1, null)
                "input.cut" -> connection.performContextMenuAction(android.R.id.cut)
                "input.copy" -> connection.performContextMenuAction(android.R.id.copy)
                "input.paste" -> connection.performContextMenuAction(android.R.id.paste)
                "input.select_all" -> connection.performContextMenuAction(android.R.id.selectAll)
                "input.select_word" -> selectWord(connection, info)
                "input.key_code", "input.key_event" -> keyPair(value).also { sendKey(connection, it.first, it.second) }
                "input.cursor" -> {
                    val combination =
                        when (value) {
                            "Left" -> "DPAD_LEFT"
                            "Right" -> "DPAD_RIGHT"
                            "Up" -> "DPAD_UP"
                            "Down" -> "DPAD_DOWN"
                            "Previous word" -> "CTRL+DPAD_LEFT"
                            "Next word" -> "CTRL+DPAD_RIGHT"
                            "Line start" -> "MOVE_HOME"
                            "Line end" -> "MOVE_END"
                            "Document start" -> "CTRL+MOVE_HOME"
                            "Document end" -> "CTRL+MOVE_END"
                            else -> error(tr("Déplacement de curseur inconnu"))
                        }
                    val (code, meta) = keyPair(combination)
                    sendKey(connection, code, meta)
                }
                "keyboard.ime_action" -> {
                    val requested =
                        when (value) {
                            "Current editor action" ->
                                if (info.actionLabel != null) info.actionId
                                else info.imeOptions and EditorInfo.IME_MASK_ACTION
                            "Go" -> EditorInfo.IME_ACTION_GO
                            "Search" -> EditorInfo.IME_ACTION_SEARCH
                            "Send" -> EditorInfo.IME_ACTION_SEND
                            "Next" -> EditorInfo.IME_ACTION_NEXT
                            "Done" -> EditorInfo.IME_ACTION_DONE
                            "Previous" -> EditorInfo.IME_ACTION_PREVIOUS
                            else -> error(tr("Action de champ inconnue"))
                        }
                    check(requested != EditorInfo.IME_ACTION_NONE && requested != EditorInfo.IME_ACTION_UNSPECIFIED) { tr("Le champ n’indique aucune action") }
                    connection.performEditorAction(requested)
                }
                else -> error(tr("Interaction inconnue"))
            }
            return tr("Envoyé au champ actif")
        } finally { service.requestEditor(false) }
    }

    @RequiresApi(33)
    private fun sendKey(connection: AccessibilityInputConnection, code: Int, modifiers: Int) {
        val time = SystemClock.uptimeMillis()
        val down = KeyEvent(time, time, KeyEvent.ACTION_DOWN, code, 0, modifiers,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_SOFT_KEYBOARD, InputDevice.SOURCE_KEYBOARD)
        connection.sendKeyEvent(down)
        connection.sendKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
    }

    @RequiresApi(33)
    private fun selectWord(connection: AccessibilityInputConnection, info: EditorInfo) {
        val variation = info.inputType and InputType.TYPE_MASK_VARIATION
        val klass = info.inputType and InputType.TYPE_MASK_CLASS
        check(!(klass == InputType.TYPE_CLASS_TEXT && variation in setOf(InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD)) &&
            !(klass == InputType.TYPE_CLASS_NUMBER && variation == InputType.TYPE_NUMBER_VARIATION_PASSWORD)) {
            tr("La sélection de mot est indisponible dans les champs protégés")
        }
        // Only this explicit action inspects a bounded editor excerpt. No text leaves the method.
        val sample = connection.getSurroundingText(128, 128, 0) ?: error(tr("Le champ n’a fourni aucune sélection de texte"))
        check(sample.offset >= 0) { tr("Le champ n’a pas fourni la position du texte") }
        check(sample.text.length <= 512) { tr("Annulez la sélection en cours avant de sélectionner un mot") }
        val text = sample.text.toString()
        val caret = sample.selectionEnd.coerceIn(0, text.length)
        val i = if (caret < text.length && text[caret].isLetterOrDigit()) caret else caret - 1
        check(i in text.indices && text[i].isLetterOrDigit()) { tr("Aucun mot sous le curseur") }
        val words = BreakIterator.getWordInstance().apply { setText(text) }
        val start = words.preceding(i + 1)
        val end = words.following(i)
        check(start >= 0 && end > start) { tr("Limites du mot indisponibles") }
        connection.setSelection(sample.offset + start, sample.offset + end)
    }
}
