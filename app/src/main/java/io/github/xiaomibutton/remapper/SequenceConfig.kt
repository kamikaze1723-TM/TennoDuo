package io.github.xiaomibutton.remapper

import kotlinx.coroutines.delay
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener

internal fun encodeActionSpec(action: ActionSpec): JSONObject = JSONObject().apply {
    put("kind", action.kind.name)
    put("value", action.value)
    put("extra", action.extra)
    if (action.label.isNotEmpty()) put("label", action.label)
}

internal fun decodeActionSpec(item: JSONObject) = ActionSpec(ActionKind.valueOf(item.get("kind") as String),
    item.get("value") as String, item.get("extra") as String, if (item.has("label")) item.get("label") as String else "")

internal data class SequenceStep(val action: ActionSpec, val delayMs: Int = 0)
internal data class SequenceConfig(val steps: List<SequenceStep>, val repeatCount: Int = 1) {
    private fun validate() {
        require(steps.size in 1..MAX_STEPS) { tr("Choisissez entre 1 et {0} étapes", MAX_STEPS) }
        require(repeatCount in 1..MAX_REPEAT) { tr("Choisissez entre 1 et {0} répétitions", MAX_REPEAT) }
        for (step in steps) {
            require(step.action.kind != ActionKind.SEQUENCE) { tr("Une suite ne peut pas contenir une autre suite") }
            require(step.delayMs in 0..MAX_DELAY) { tr("Le délai doit être compris entre 0 et {0} ms", MAX_DELAY) }
            validateAction(step.action)
        }
        val totalDelay = steps.sumOf { it.delayMs } * repeatCount - steps.last().delayMs
        require(totalDelay <= 60_000) { tr("Le temps total entre les actions ne doit pas dépasser une minute") }
    }

    fun toAction(): ActionSpec {
        validate()
        val records = JSONArray()
        steps.forEach { step -> records.put(JSONObject().put("action", encodeActionSpec(step.action)).put("delayMs", step.delayMs)) }
        val raw = JSONObject().put("version", 1).put("repeat", repeatCount).put("steps", records).toString()
        require(raw.length <= MAX_LENGTH) { tr("La suite est trop longue pour être enregistrée") }
        return ActionSpec(ActionKind.SEQUENCE, raw)
    }

    suspend fun run(perform: suspend (ActionSpec) -> String, wait: suspend (Long) -> Unit = { delay(it) }): String {
        var result = ""
        for (run in 1..repeatCount) {
            for ((i, step) in steps.withIndex()) {
                result = perform(step.action)
                check(!result.startsWith("Error:")) { tr("Étape {0} : {1}", i + 1, result.removePrefix("Error:").trim()) }
                if (step.delayMs > 0 && (i < steps.lastIndex || run < repeatCount)) wait(step.delayMs.toLong())
            }
        }
        return tr("{0} actions effectuées · {1}", steps.size * repeatCount, result)
    }

    companion object {
        const val MAX_LENGTH = 16_384
        const val MAX_STEPS = 12
        const val MAX_REPEAT = 5
        const val MAX_DELAY = 10_000

        fun fromAction(action: ActionSpec): SequenceConfig {
            require(action.kind == ActionKind.SEQUENCE && action.value.length <= MAX_LENGTH &&
                action.extra.isEmpty() && action.label.isEmpty()) { tr("Suite invalide") }
            val parser = JSONTokener(action.value)
            val root = parser.nextValue() as? JSONObject ?: error(tr("Un objet de suite est attendu"))
            require(parser.nextClean() == 0.toChar() && root.get("version") == 1) { tr("Format de suite invalide") }
            val repeats = root.get("repeat") as? Int ?: error(tr("Nombre de répétitions invalide"))
            val items = root.getJSONArray("steps")
            require(items.length() in 1..MAX_STEPS) { tr("Longueur de suite invalide") }
            val steps = List(items.length()) { i ->
                val item = items.getJSONObject(i)
                val child = decodeActionSpec(item.getJSONObject("action"))
                val delayMs = item.get("delayMs") as? Int ?: error(tr("Délai d’étape invalide"))
                SequenceStep(child, delayMs)
            }
            return SequenceConfig(steps, repeats).also { it.validate() }
        }
    }
}
