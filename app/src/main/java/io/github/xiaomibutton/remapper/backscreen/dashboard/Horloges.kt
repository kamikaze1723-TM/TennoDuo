package io.github.xiaomibutton.remapper.backscreen.dashboard

import android.graphics.Typeface
import android.net.Uri
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Calendar
import io.github.xiaomibutton.remapper.Langue
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal fun DashboardStore.nombre(cle: String, defaut: Float): Float =
    value(cle).toFloatOrNull()?.takeIf(Float::isFinite) ?: defaut

internal val CADRANS = listOf("Digital", "Analog", "Empilée", "En lettres", "Rétro", "Arcs", "Binaire")
internal val GRAISSES = listOf("Fine", "Légère", "Normale", "Moyenne", "Grasse", "Noire")
internal val POLICES = listOf("Système", "Serif", "Monospace", "Condensée", "Cursive")

internal fun graisse(nom: String) =
    when (nom) {
        "Fine" -> FontWeight.Thin
        "Légère" -> FontWeight.Light
        "Normale" -> FontWeight.Normal
        "Moyenne" -> FontWeight.Medium
        "Grasse" -> FontWeight.Bold
        "Noire" -> FontWeight.Black
        else -> FontWeight.SemiBold
    }

internal fun police(nom: String): FontFamily? =
    when (nom) {
        "Serif" -> FontFamily.Serif
        "Monospace" -> FontFamily.Monospace
        "Cursive" -> FontFamily.Cursive
        "Condensée" -> FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))
        else -> null
    }

/** La police importée par l’utilisateur, si [cle] en contient une. */
@Composable
internal fun policeImportee(s: DashboardStore, cle: String): FontFamily? {
    val adresse = s.value(cle)
    val police by
        produceState<FontFamily?>(null, adresse) {
            value =
                if (adresse.isBlank()) null
                else
                    withContext(Dispatchers.IO) {
                        runCatching {
                            s.context.contentResolver.openFileDescriptor(Uri.parse(adresse), "r")?.use {
                                FontFamily(Typeface.Builder(it.fileDescriptor).build())
                            }
                        }
                            .getOrNull()
                    }
        }
    return police
}

/** Où se place l’horloge : 0 à 100 % dans chaque sens, 50 au centre. */
internal fun placeHorloge(s: DashboardStore) =
    BiasAlignment(
        s.nombre("clockX", 50f).coerceIn(0f, 100f) / 50f - 1f,
        s.nombre("clockY", 50f).coerceIn(0f, 100f) / 50f - 1f,
    )

internal val FORMATS_DATE =
    linkedMapOf(
        "Courte" to "EEE d MMM",
        "Longue" to "EEEE d MMMM",
        "Chiffres" to "dd/MM/yyyy",
        "Jour seul" to "EEEE",
        "Jour et mois" to "d MMMM",
    )

internal fun date(motif: String, quand: Long): String =
    runCatching { java.text.SimpleDateFormat(motif, Locale.forLanguageTag(Langue.code)).format(java.util.Date(quand)) }.getOrDefault(motif)

internal fun vingtQuatreHeures(s: DashboardStore) =
    when (s.value("format")) {
        "12 hour" -> false
        "24 hour" -> true
        else -> DateFormat.is24HourFormat(s.context)
    }

private val unites =
    listOf(
        "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf", "dix", "onze", "douze",
        "treize", "quatorze", "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf",
    )
private val dizaines = mapOf(2 to "vingt", 3 to "trente", 4 to "quarante", 5 to "cinquante")

private fun feminin(n: Int): String =
    when {
        n == 1 -> "une"
        n < 20 -> unites[n]
        n % 10 == 0 -> dizaines.getValue(n / 10)
        n % 10 == 1 -> dizaines.getValue(n / 10) + " et une"
        else -> dizaines.getValue(n / 10) + "-" + unites[n % 10]
    }

private fun nombreAnglais(n: Int): String {
    val petits =
        listOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
            "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen")
    if (n < 20) return petits[n]
    val dizaine = listOf("twenty", "thirty", "forty", "fifty")[n / 10 - 2]
    return if (n % 10 == 0) dizaine else "$dizaine-${petits[n % 10]}"
}

private fun heureAnglaise(h: Int, m: Int): String {
    if (m == 0 && h == 0) return "midnight"
    if (m == 0 && h == 12) return "noon"
    val heure = nombreAnglais((h % 12).let { if (it == 0) 12 else it })
    return when {
        m == 0 -> "$heure o’clock"
        m < 10 -> "$heure oh ${nombreAnglais(m)}"
        else -> "$heure ${nombreAnglais(m)}"
    }
}

private fun nombreEspagnol(n: Int): String {
    val petits =
        listOf(
            "cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve", "diez", "once", "doce",
            "trece", "catorce", "quince", "dieciséis", "diecisiete", "dieciocho", "diecinueve", "veinte", "veintiuno",
            "veintidós", "veintitrés", "veinticuatro", "veinticinco", "veintiséis", "veintisiete", "veintiocho",
            "veintinueve")
    if (n < 30) return petits[n]
    val dizaine = listOf("treinta", "cuarenta", "cincuenta")[n / 10 - 3]
    return if (n % 10 == 0) dizaine else "$dizaine y ${petits[n % 10]}"
}

private fun heureEspagnole(h: Int, m: Int): String {
    if (m == 0 && h == 0) return "medianoche"
    if (m == 0 && h == 12) return "mediodía"
    val douze = (h % 12).let { if (it == 0) 12 else it }
    val heure = if (douze == 1) "la una" else "las ${nombreEspagnol(douze)}"
    return when (m) {
        0 -> "$heure en punto"
        15 -> "$heure y cuarto"
        30 -> "$heure y media"
        else -> "$heure y ${nombreEspagnol(m)}"
    }
}

private fun nombreAllemand(n: Int): String {
    val petits =
        listOf(
            "null", "eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun", "zehn", "elf", "zwölf",
            "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn")
    if (n < 20) return petits[n]
    val dizaine = listOf("zwanzig", "dreißig", "vierzig", "fünfzig")[n / 10 - 2]
    return when (n % 10) {
        0 -> dizaine
        1 -> "einund$dizaine"
        else -> "${petits[n % 10]}und$dizaine"
    }
}

private fun heureAllemande(h: Int, m: Int): String {
    if (m == 0 && h == 0) return "Mitternacht"
    if (m == 0 && h == 12) return "Mittag"
    val heure = if (h == 1) "ein Uhr" else "${nombreAllemand(h)} Uhr"
    return if (m == 0) heure else "$heure ${nombreAllemand(m)}"
}

/** L’heure telle qu’on la dit : « vingt et une heures trente ». */
internal fun heureEnLettres(h: Int, m: Int): String {
    val pack = Langue.packs[Langue.code]
    pack?.heureEnLettres(h, m)?.let { return it }
    if (pack != null && pack.code !in Langue.DISPONIBLES) return heureAnglaise(h, m)
    when (Langue.code) {
        "en" -> return heureAnglaise(h, m)
        "es" -> return heureEspagnole(h, m)
        "de" -> return heureAllemande(h, m)
    }
    val heure =
        when (h) {
            0 -> "minuit"
            12 -> "midi"
            1 -> "une heure"
            else -> feminin(h) + " heures"
        }
    return if (m == 0) heure else "$heure ${feminin(m)}"
}

@Composable
internal fun ClockFace(
    s: DashboardStore,
    time: Long,
    dim: Boolean,
    fallback: Color = Color(0xffddb69e),
    /** Un cadran précis, à taille fixe, pour les vignettes des réglages. */
    vignette: String? = null,
) {
    val col = ink(s, "Clock", fallback)
    val c = Calendar.getInstance().apply { timeInMillis = time }
    val k = if (vignette != null) .58f else if (dim) 1f else s.nombre("clockSize", 100f).coerceIn(40f, 320f) / 100f
    val h24 = vingtQuatreHeures(s)
    val secondes = !dim && vignette == null && s.flag("Seconds")
    val h = c.get(Calendar.HOUR_OF_DAY)
    val m = c.get(Calendar.MINUTE)
    val sec = c.get(Calendar.SECOND)
    val hAffichee = if (h24) h else (h % 12).let { if (it == 0) 12 else it }
    val heures = if (h24) "%02d".format(h) else "$hAffichee"
    val minutes = "%02d".format(m)
    val famille = policeImportee(s, "font") ?: police(s.value("clockFont", "Système"))
    val espace = if (dim || vignette != null) 0f else s.nombre("clockSpacing", 0f)
    val style =
        MaterialTheme.typography.headlineLarge.copy(
            fontSize = (36 * k).sp,
            lineHeight = (41 * k).sp,
            letterSpacing = (-1.35f * k + espace).sp,
            fontWeight = graisse(s.value("clockWeight")),
            fontFamily = famille,
            color = col,
            shadow =
                if (!dim && s.flag("clockShadow")) Shadow(Color.Black.copy(alpha = .65f), Offset(0f, 2f * k), 9f * k)
                else null,
        )
    when (vignette ?: s.value(if (dim) "dimFace" else "clockFace", "Digital")) {
        "Analog" -> Aiguilles(col, (if (dim) 60 else 72) * k, c, secondes)
        "Empilée" ->
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val gros = style.copy(fontSize = (44 * k).sp, lineHeight = (41 * k).sp)
                Text(heures, style = gros)
                Text(minutes, style = gros.copy(color = ink(s, "Clock accent", col.copy(alpha = .62f))))
                if (secondes) Text("%02d".format(sec), style = style.copy(fontSize = (16 * k).sp, lineHeight = (18 * k).sp))
            }
        "En lettres" ->
            Text(
                heureEnLettres(h, m),
                Modifier.widthIn(max = (190 * k).dp),
                style = style.copy(fontSize = (24 * k).sp, lineHeight = (27 * k).sp, letterSpacing = espace.sp),
                textAlign = TextAlign.Center,
            )
        "Rétro" -> Segments(col, heures.padStart(2, ' '), minutes, if (secondes) "%02d".format(sec) else null, k)
        "Arcs" -> Arcs(col, ink(s, "Clock accent", col.copy(alpha = .55f)), c, secondes, k, "$heures:$minutes", style)
        "Binaire" -> Binaire(col, listOf(h / 10, h % 10, m / 10, m % 10) + if (secondes) listOf(sec / 10, sec % 10) else emptyList(), k)
        else ->
            Text(
                "$heures:$minutes" +
                    (if (secondes) ":%02d".format(sec) else "") +
                    if (h24) "" else if (h < 12) " AM" else " PM",
                style = style,
            )
    }
}

@Composable
private fun Aiguilles(col: Color, taille: Float, c: Calendar, secondes: Boolean) {
    Canvas(Modifier.size(taille.dp)) {
        val r = size.minDimension * .46f
        val e = size.minDimension / 200f
        fun point(angle: Double, longueur: Float) =
            center + Offset((sin(angle) * longueur).toFloat(), (-cos(angle) * longueur).toFloat())
        for (i in 0 until 12) drawLine(
            col.copy(alpha = .6f), point(i * PI / 6, r * .87f), point(i * PI / 6, r), 2f * e)
        fun aiguille(angle: Double, longueur: Float, largeur: Float) =
            drawLine(col, center, point(angle, longueur), largeur * e, StrokeCap.Round)
        aiguille((c.get(Calendar.HOUR) + c.get(Calendar.MINUTE) / 60.0) * PI / 6, r * .54f, 5f)
        aiguille(c.get(Calendar.MINUTE) * PI / 30, r * .82f, 3.5f)
        if (secondes) aiguille(c.get(Calendar.SECOND) * PI / 30, r * .91f, 1.8f)
        drawCircle(col, 3f * e)
    }
}

@Composable
private fun Arcs(col: Color, second: Color, c: Calendar, secondes: Boolean, k: Float, heure: String, style: TextStyle) {
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size((104 * k).dp)) {
            val epais = size.minDimension * .045f
            fun arc(rang: Int, part: Float, couleur: Color) {
                val marge = epais * (.6f + rang * 1.5f)
                val place = Offset(marge, marge)
                val taille = Size(size.width - 2 * marge, size.height - 2 * marge)
                drawArc(couleur.copy(alpha = .16f), 0f, 360f, false, place, taille, style = Stroke(epais))
                drawArc(couleur, -90f, 360 * part, false, place, taille, style = Stroke(epais, cap = StrokeCap.Round))
            }
            val m = c.get(Calendar.MINUTE)
            arc(0, (c.get(Calendar.HOUR) + m / 60f) / 12f, col)
            arc(1, m / 60f, second)
            if (secondes) arc(2, c.get(Calendar.SECOND) / 60f, col.copy(alpha = .7f))
        }
        Text(heure, style = style.copy(fontSize = (21 * k).sp, lineHeight = (24 * k).sp, letterSpacing = 0.sp))
    }
}

@Composable
private fun Binaire(col: Color, chiffres: List<Int>, k: Float) {
    Canvas(Modifier.size((chiffres.size * 17 * k).dp, (68 * k).dp)) {
        val pas = size.width / chiffres.size
        val ligne = size.height / 4
        chiffres.forEachIndexed { x, n ->
            for (bit in 0..3) {
                val centre = Offset(pas * (x + .5f), ligne * (3 - bit + .5f))
                val allume = n shr bit and 1 == 1
                drawCircle(col.copy(alpha = if (allume) 1f else .16f), minOf(pas, ligne) * .34f, centre)
            }
        }
    }
}

private val segments =
    mapOf(
        '0' to "abcdef", '1' to "bc", '2' to "abged", '3' to "abgcd", '4' to "fgbc",
        '5' to "afgcd", '6' to "afgedc", '7' to "abc", '8' to "abcdefg", '9' to "abfgcd",
    )

@Composable
private fun Segments(col: Color, heures: String, minutes: String, secondes: String?, k: Float) {
    val groupes = listOfNotNull(heures, minutes, secondes)
    val largeur = groupes.size * 2f + (groupes.size - 1) * .5f
    Canvas(Modifier.size((largeur * 27 * k).dp, (48 * k).dp)) {
        val u = size.width / largeur
        var x = 0f
        groupes.forEachIndexed { i, groupe ->
            groupe.forEach { chiffre ->
                segment(chiffre, Offset(x + u * .1f, 0f), Size(u * .8f, size.height), col)
                x += u
            }
            if (i < groupes.lastIndex) {
                for (y in listOf(.32f, .68f)) drawCircle(col, u * .085f, Offset(x + u * .25f, size.height * y))
                x += u * .5f
            }
        }
    }
}

private fun DrawScope.segment(chiffre: Char, o: Offset, t: Size, col: Color) {
    val e = t.width * .17f
    val d = e * .75f
    val allumes = segments[chiffre].orEmpty()
    fun trait(nom: Char, x0: Float, y0: Float, x1: Float, y1: Float) =
        drawLine(
            col.copy(alpha = if (nom in allumes) 1f else .09f),
            o + Offset(x0, y0),
            o + Offset(x1, y1),
            e,
            StrokeCap.Round,
        )
    val g = e / 2
    val dr = t.width - e / 2
    val h = e / 2
    val m = t.height / 2
    val b = t.height - e / 2
    trait('a', g + d, h, dr - d, h)
    trait('b', dr, h + d, dr, m - d)
    trait('c', dr, m + d, dr, b - d)
    trait('d', g + d, b, dr - d, b)
    trait('e', g, m + d, g, b - d)
    trait('f', g, h + d, g, m - d)
    trait('g', g + d, m, dr - d, m)
}
