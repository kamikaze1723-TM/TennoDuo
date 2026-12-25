package io.github.xiaomibutton.remapper.backscreen.dashboard

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

/** Retouches communes à tous les fonds : luminosité, contraste, couleurs, flou, voile et vignette. */
internal object Filtres {
    private data class Valeurs(
        val luminosite: Float,
        val contraste: Float,
        val saturation: Float,
        val teinte: Float,
        val flou: Float,
    ) {
        val neutre
            get() = luminosite == 100f && contraste == 100f && saturation == 100f && teinte == 0f && flou == 0f
    }

    private fun lire(s: DashboardStore) =
        Valeurs(
            s.nombre("filtreLuminosite", 100f).coerceIn(10f, 200f),
            s.nombre("filtreContraste", 100f).coerceIn(20f, 220f),
            s.nombre("filtreSaturation", 100f).coerceIn(0f, 250f),
            s.nombre("filtreTeinte", 0f).coerceIn(-180f, 180f),
            s.nombre("filtreFlou", 0f).coerceIn(0f, 40f),
        )

    /** Pour une page web, les mêmes retouches en CSS. */
    fun css(s: DashboardStore): String {
        val v = lire(s)
        if (v.neutre) return ""
        return String.format(
            Locale.ROOT,
            "brightness(%.2f) contrast(%.2f) saturate(%.2f) hue-rotate(%.0fdeg)%s",
            v.luminosite / 100,
            v.contraste / 100,
            v.saturation / 100,
            v.teinte,
            if (v.flou > 0) String.format(Locale.ROOT, " blur(%.1fpx)", v.flou / 2) else "",
        )
    }

    /** Pour une vue ou une image Android ; null si rien n’est modifié. */
    fun effet(s: DashboardStore, densite: Float): RenderEffect? {
        val v = lire(s)
        if (v.neutre) return null
        val m = ColorMatrix()
        val l = v.luminosite / 100
        m.setScale(l, l, l, 1f)
        val c = v.contraste / 100
        val t = 127.5f * (1 - c)
        m.postConcat(ColorMatrix(floatArrayOf(c, 0f, 0f, 0f, t, 0f, c, 0f, 0f, t, 0f, 0f, c, 0f, t, 0f, 0f, 0f, 1f, 0f)))
        m.postConcat(ColorMatrix().apply { setSaturation(v.saturation / 100) })
        if (v.teinte != 0f) m.postConcat(rotation(v.teinte))
        val couleur = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(m))
        val rayon = v.flou * densite / 2
        return if (rayon < .5f) couleur else RenderEffect.createBlurEffect(rayon, rayon, couleur, Shader.TileMode.CLAMP)
    }

    /** Rotation de teinte à luminance constante, comme `hue-rotate` en CSS. */
    private fun rotation(degres: Float): ColorMatrix {
        val a = Math.toRadians(degres.toDouble())
        val c = cos(a).toFloat()
        val s = sin(a).toFloat()
        return ColorMatrix(
            floatArrayOf(
                .213f + c * .787f - s * .213f, .715f - c * .715f - s * .715f, .072f - c * .072f + s * .928f, 0f, 0f,
                .213f - c * .213f + s * .143f, .715f + c * .285f + s * .140f, .072f - c * .072f - s * .283f, 0f, 0f,
                .213f - c * .213f - s * .787f, .715f - c * .715f + s * .715f, .072f + c * .928f + s * .072f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f,
            ),
        )
    }

    fun modifier(s: DashboardStore, densite: Float): Modifier {
        val effet = effet(s, densite)?.asComposeRenderEffect() ?: return Modifier
        return Modifier.graphicsLayer {
            renderEffect = effet
            clip = true
        }
    }

    fun voile(s: DashboardStore) = s.nombre("voileOpacite", 0f) > 0f || s.nombre("vignette", 0f) > 0f
}

/** Une couleur posée sur le fond, et des bords assombris : utile pour garder l’heure lisible. */
@Composable
internal fun Voile(s: DashboardStore) {
    val opacite = s.nombre("voileOpacite", 0f).coerceIn(0f, 100f) / 100f
    val vignette = s.nombre("vignette", 0f).coerceIn(0f, 100f) / 100f
    if (opacite == 0f && vignette == 0f) return
    val couleur = ink(s, "Voile", Color.Black)
    Canvas(Modifier.fillMaxSize()) {
        if (opacite > 0f) drawRect(couleur.copy(alpha = opacite))
        if (vignette > 0f)
            drawRect(
                Brush.radialGradient(
                    0f to Color.Transparent,
                    .45f to Color.Transparent,
                    1f to Color.Black.copy(alpha = vignette),
                    center = center,
                    radius = size.maxDimension * .62f,
                ),
            )
    }
}

internal const val DEGRADE = "Dégradé"
internal val FONDS_ANIMES = listOf("Aurore boréale", "Plasma", "Étoiles", "Grille néon", "Lave", "Vagues")

@Composable
internal fun FondDegrade(s: DashboardStore, phase: Float, modifier: Modifier) {
    val a = ink(s, "Fond 1", Color(0xFF1B1035))
    val b = ink(s, "Fond 2", Color(0xFF7C2D5E))
    val c = ink(s, "Fond 3", Color(0xFFFF9B6A))
    val angle = Math.toRadians((s.nombre("degradeAngle", 45f) + phase * 360f).toDouble())
    val radial = s.value("degradeForme") == "Radial"
    Canvas(modifier.fillMaxSize()) {
        val couleurs = if (s.flag("degradeTrois", true)) listOf(a, b, c) else listOf(a, b)
        if (radial) {
            val d = Offset((cos(angle) * size.width * .18f).toFloat(), (sin(angle) * size.height * .18f).toFloat())
            drawRect(Brush.radialGradient(couleurs.reversed(), center + d, size.maxDimension * .72f))
        } else {
            val r = (size.width * kotlin.math.abs(cos(angle)) + size.height * kotlin.math.abs(sin(angle))) / 2
            val d = Offset((cos(angle) * r).toFloat(), (sin(angle) * r).toFloat())
            drawRect(Brush.linearGradient(couleurs, center - d, center + d))
        }
    }
}

/** [phase] fait un tour de 0 à 1 : chaque motif y boucle sans à-coup. */
internal const val NUANCEUR =
    """
uniform float2 bounds;
uniform float phase, offset, motif;
layout(color) uniform half4 fond;
layout(color) uniform half4 teinte1;
layout(color) uniform half4 teinte2;

float alea(float2 p) {
    p = fract(p * float2(123.34, 456.21));
    p += dot(p, p + 45.32);
    return fract(p.x * p.y);
}

half4 main(float2 pixel) {
    float2 uv = (pixel + float2(offset, 0.0)) / bounds.y;
    float2 n = pixel / bounds;
    float a = 6.283185 * phase;
    float x = 0.0;
    float y = 0.0;
    if (motif < 0.5) {
        for (int i = 0; i < 3; i++) {
            float f = float(i);
            float ligne = 0.32 + 0.16 * f + 0.11 * sin(uv.x * (2.1 + f) + a + f * 2.0) + 0.05 * sin(uv.x * 5.3 - a * 2.0 + f);
            float d = n.y - ligne;
            float v = d < 0.0 ? exp(d * 5.0) : exp(-d * 26.0);
            v *= 0.62 + 0.38 * sin(uv.x * 22.0 + a * 2.0 + f * 4.0);
            if (i == 1) { y += v * 0.6; } else { x += v * 0.5; }
        }
    } else if (motif < 1.5) {
        float v = sin(uv.x * 5.0 + a) + sin(uv.y * 6.0 - a) + sin((uv.x + uv.y) * 4.5 + a * 2.0)
            + sin(length(uv - float2(0.8 + 0.3 * sin(a), 0.5 + 0.3 * cos(a))) * 9.0);
        x = 0.5 + 0.5 * sin(v * 1.6);
        y = 0.5 + 0.5 * cos(v * 1.6 + 1.0);
        y *= 0.8;
    } else if (motif < 2.5) {
        for (int i = 0; i < 3; i++) {
            float f = float(i);
            float2 g = uv * (9.0 + f * 7.0);
            float2 c = floor(g);
            float r = alea(c + f * 17.0);
            float2 p = fract(g) - 0.5 - 0.35 * (float2(alea(c + 3.1), alea(c + 7.7)) - 0.5);
            float eclat = 0.55 + 0.45 * sin(a * (1.0 + floor(r * 4.0)) + r * 40.0);
            float etoile = step(0.72, r) * smoothstep(0.13, 0.0, length(p)) * eclat;
            if (r > 0.9) { y += etoile; } else { x += etoile; }
        }
        x += 0.10 * (0.5 + 0.5 * sin(uv.x * 2.0 + uv.y * 3.0 + a));
    } else if (motif < 3.5) {
        float h = n.y - 0.46;
        if (h > 0.004) {
            float z = 0.16 / h;
            float2 g = float2((n.x - 0.5) * z * 5.0, z * 3.0 + phase * 8.0);
            float2 q = abs(fract(g) - 0.5);
            float l = smoothstep(0.42, 0.5, max(q.x, q.y));
            x = l * clamp(h * 3.6 + 0.12, 0.0, 1.0);
        } else {
            float d = length((pixel - bounds * float2(0.5, 0.40)) / bounds.y);
            float bandes = n.y < 0.30 ? 1.0 : step(0.32, fract((n.y - 0.30) * 24.0));
            y = smoothstep(0.262, 0.250, d) * bandes + 0.35 * exp(-d * 4.0);
        }
        x += 0.8 * exp(-abs(h) * 90.0);
    } else if (motif < 4.5) {
        float m = 0.0;
        for (int i = 0; i < 7; i++) {
            float f = float(i);
            float2 c = float2(bounds.x / bounds.y * (0.5 + 0.42 * sin(a + f * 2.4)), 0.5 + 0.46 * cos(a * (1.0 + mod(f, 2.0)) + f * 1.7));
            float r = 0.11 + 0.035 * mod(f, 3.0);
            m += r * r / (dot(uv - c, uv - c) + 0.002);
        }
        x = smoothstep(0.85, 1.05, m);
        y = smoothstep(1.2, 3.0, m);
    } else {
        for (int i = 0; i < 5; i++) {
            float f = float(i);
            float ligne = 0.36 + f * 0.13 + 0.055 * sin(uv.x * (3.0 + f * 0.7) + a * (1.0 + mod(f, 2.0)) + f * 1.9);
            float v = smoothstep(ligne - 0.004, ligne + 0.004, n.y);
            x = mix(x, 0.18 + f * 0.13, v);
            y = mix(y, f * 0.16, v);
        }
    }
    half3 c = fond.rgb;
    c = mix(c, teinte1.rgb, half(clamp(x, 0.0, 1.0)));
    c = mix(c, teinte2.rgb, half(clamp(y, 0.0, 1.0)));
    return half4(c, 1.0);
}
"""

@androidx.annotation.RequiresApi(33)
@Composable
internal fun FondAnime(s: DashboardStore, motif: String, phase: Float, decalage: Float, modifier: Modifier) {
    val rang = FONDS_ANIMES.indexOf(motif).coerceAtLeast(0)
    val fond = ink(s, "Fond 1", Color(0xFF060814))
    val t1 = ink(s, "Fond 2", Color(0xFF22D3EE))
    val t2 = ink(s, "Fond 3", Color(0xFFFF4F9A))
    val nuanceur = remember { RuntimeShader(NUANCEUR.trim()) }
    val pinceau = remember(nuanceur) { ShaderBrush(nuanceur) }
    Canvas(modifier.fillMaxSize()) {
        nuanceur.setFloatUniform("bounds", size.width, size.height)
        nuanceur.setFloatUniform("phase", phase)
        nuanceur.setFloatUniform("offset", decalage)
        nuanceur.setFloatUniform("motif", rang.toFloat())
        nuanceur.setColorUniform("fond", fond.toArgb())
        nuanceur.setColorUniform("teinte1", t1.toArgb())
        nuanceur.setColorUniform("teinte2", t2.toArgb())
        drawRect(pinceau)
    }
}
