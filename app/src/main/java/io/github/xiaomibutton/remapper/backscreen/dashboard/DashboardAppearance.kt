package io.github.xiaomibutton.remapper.backscreen.dashboard

import io.github.xiaomibutton.remapper.tr
import android.graphics.Bitmap
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import java.util.Calendar
import kotlin.math.*
import kotlinx.coroutines.*

@Composable
internal fun Scene(
    s: DashboardStore,
    faceDown: Boolean,
    tilt: Float,
    lit: Boolean = true,
    locked: Boolean = false,
) {
    SceneSeule(s, faceDown, tilt, lit, locked)
    Voile(s)
    Elements(s, lit, locked)
}

@Composable
private fun SceneSeule(s: DashboardStore, faceDown: Boolean, tilt: Float, lit: Boolean, locked: Boolean) {
    val kind = s.value("scene", DashboardStore.WALLPAPER)
    val wanted = s.value("effect", "Off")
    if (kind == DashboardStore.WALLPAPER &&
        wanted == "Off" &&
        !s.flag("CRT lines") &&
        !(faceDown && s.flag("Table lights")))
        return
    val bg =
        when (kind) {
            DashboardStore.WALLPAPER,
            SCENE_HTML -> Color.Transparent
            "Solid color" -> ink(s, "Background", MaterialTheme.colorScheme.surface)
            else -> MaterialTheme.colorScheme.surface
        }
    val accent = ink(s, "Live wallpaper color", MaterialTheme.colorScheme.primary)
    val soft = MaterialTheme.colorScheme.secondaryContainer
    val x = if (s.flag("Tilt parallax")) tilt * 16f else 0f
    val retouche = Filtres.modifier(s, androidx.compose.ui.platform.LocalDensity.current.density)
    Box(Modifier.fillMaxSize().background(bg).clipToBounds()) {
        if (kind == SCENE_HTML) FondHtmlAffiche(s, lit, locked, if (s.flag("Tilt parallax")) tilt else 0f)
        val uri = s.value("backdrop")
        if (kind == "Photo" || kind == "Video") {
            val frame by
                produceState<Bitmap?>(
                    null,
                    uri,
                    kind,
                    if (kind == "Video") lit else true,
                    s.value("playback"),
                    s.value("clipStart"),
                    s.value("clipEnd"),
                ) {
                    if (uri.isBlank()) return@produceState
                    // The last frame stays on the glass while the rear display is dimmed.
                    if (kind == "Video" && !lit && value != null) return@produceState
                    withContext(Dispatchers.IO) {
                        runCatching {
                            if (kind == "Photo") value = decode(s.context, Uri.parse(uri))
                            else {
                                val meta = MediaMetadataRetriever()
                                try {
                                    meta.setDataSource(s.context, Uri.parse(uri))
                                    val duration =
                                        (meta
                                                .extractMetadata(
                                                    MediaMetadataRetriever.METADATA_KEY_DURATION,
                                                )
                                                ?.toLongOrNull() ?: 1L)
                                            .coerceAtLeast(1)
                                    val a =
                                        ((s.value("clipStart").toDoubleOrNull() ?: 0.0) * 1000)
                                            .toLong()
                                            .coerceIn(0, duration - 1)
                                    val b =
                                        (s.value("clipEnd").toDoubleOrNull()?.times(1000)?.toLong()
                                                ?: duration)
                                            .coerceIn(a + 1, duration)
                                    val start = SystemClock.elapsedRealtime()
                                    val length = b - a
                                    val mode = s.value("playback", "Loop")
                                    val width =
                                        (meta
                                                .extractMetadata(
                                                    MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH,
                                                )
                                                ?.toIntOrNull() ?: 640)
                                            .coerceAtLeast(1)
                                    val height =
                                        (meta
                                                .extractMetadata(
                                                    MediaMetadataRetriever
                                                        .METADATA_KEY_VIDEO_HEIGHT,
                                                )
                                                ?.toIntOrNull() ?: 400)
                                            .coerceAtLeast(1)
                                    val scale = 640.0 / max(width, height)
                                    while (isActive) {
                                        val passed = SystemClock.elapsedRealtime() - start
                                        val t =
                                            when (mode) {
                                                "Reverse" -> length - 1 - passed % length
                                                "Once" -> min(passed, length - 1)
                                                "Ping-pong" ->
                                                    if (passed / length % 2L == 0L) passed % length
                                                    else length - 1 - passed % length
                                                else -> passed % length
                                            }
                                        value =
                                            meta.getScaledFrameAtTime(
                                                (a + t) * 1000,
                                                MediaMetadataRetriever.OPTION_CLOSEST,
                                                (width * scale).toInt().coerceAtLeast(1),
                                                (height * scale).toInt().coerceAtLeast(1),
                                            )
                                        if (!lit || (mode == "Once" && passed >= length)) break
                                        delay(100)
                                    }
                                } finally {
                                    meta.release()
                                }
                            }
                        }
                    }
                }
            frame?.let {
                Image(
                    it.asImageBitmap(),
                    null,
                    retouche.fillMaxSize().graphicsLayer {
                        val zoom = 1.05f * s.nombre("fondZoom", 100f).coerceIn(50f, 300f) / 100f
                        translationX = x + size.width * s.nombre("fondX", 0f) / 100f
                        translationY = size.height * s.nombre("fondY", 0f) / 100f
                        scaleX = zoom
                        scaleY = zoom
                    },
                    contentScale =
                        if (s.value("framing") == "Fit") ContentScale.Fit else ContentScale.Crop,
                )
            }
        }
        val effect =
            if (wanted == "Automatic") {
                val w by reading(s.value("city"), 900000) { weather(s) }
                when (w?.getOrNull()?.code) {
                    in 51..69,
                    in 80..82 -> "Rain"
                    in 71..77,
                    85,
                    86 -> "Snow"
                    in 95..99 -> "Storm"
                    else -> "Off"
                }
            } else wanted
        val animate =
            kind in setOf("Silk", "Clay waves", "Soft metal") ||
                kind in FONDS_ANIMES ||
                (kind == DEGRADE && s.flag("degradeAnime")) ||
                effect != "Off"
        val loopTime =
            when (s.value("sceneSpeed", "Medium")) {
                "Slow" -> 36_000
                "Fast" -> 7_000
                else -> 16_000
            }
        val phase =
            if (animate && lit)
                rememberInfiniteTransition(label = "Weather and scene")
                    .animateFloat(
                        0f,
                        1f,
                        infiniteRepeatable(tween(loopTime, easing = LinearEasing)),
                        label = "Drift",
                    )
                    .value
            else 0f
        if (kind in setOf("Silk", "Clay waves", "Soft metal") &&
            android.os.Build.VERSION.SDK_INT >= 33)
            AnimatedBackdrop(kind, bg, accent, phase, x, retouche)
        if (kind in FONDS_ANIMES && android.os.Build.VERSION.SDK_INT >= 33) FondAnime(s, kind, phase, x, retouche)
        if (kind == DEGRADE) FondDegrade(s, if (s.flag("degradeAnime")) phase else 0f, retouche)
        Canvas(Modifier.fillMaxSize()) {
            if (kind == "Warm")
                drawRect(
                    Brush.linearGradient(listOf(soft.copy(alpha = .30f), bg.copy(alpha = .08f))),
                )
            if (kind == "Dark") drawRect(Color.Black.copy(alpha = .18f))
            if (effect != "Off")
                for (i in 1..36) {
                    val point =
                        Offset(
                            (i * .618f % 1f) * size.width,
                            ((i * .379f + phase * 3) % 1) * size.height,
                        )
                    if (effect == "Snow") drawCircle(accent.copy(alpha = .36f), 2f, point)
                    else drawLine(accent.copy(alpha = .28f), point, point + Offset(-4f, 11f), 1.6f)
                }
            if (effect == "Storm" && phase in 0.72f..0.74f) drawRect(Color.White.copy(alpha = .16f))
            if (s.flag("CRT lines")) {
                var y = 0f
                while (y < size.height) {
                    drawLine(Color.Black.copy(alpha = .06f), Offset(0f, y), Offset(size.width, y))
                    y += 5f
                }
            }
            if (faceDown && s.flag("Table lights"))
                drawRect(
                    accent.copy(alpha = .55f),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(8f),
                )
        }
    }
}

@Composable
internal fun AmbientFace(s: DashboardStore, locked: Boolean, wake: () -> Unit) {
    val now by
        produceState(System.currentTimeMillis()) {
            while (true) {
                value = System.currentTimeMillis()
                delay(10000)
            }
        }
    val waiting =
        remember(now, locked) {
            if (locked &&
                !io.github.xiaomibutton.remapper.backscreen.notifications.NotificationAccess
                    .lockScreen(s.context)
                    .showNotifications)
                emptyList()
            else notices(s).distinctBy { it.packageName }.take(4)
        }
    Column(
        Modifier.fillMaxSize()
            .background(Color.Black)
            .clickable(onClick = wake)
            .then(
                if (waiting.isNotEmpty() && s.flag("Edge glow"))
                    Modifier.border(2.dp, Color(0xffb77958))
                else Modifier,
            )
            .padding(8.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ClockFace(s, now, true)
        val fields = buildList {
            if (s.flag("AOD date", true)) add(date(tr("EEE d MMM"), now))
            if (s.flag("AOD battery")) add("${battery(s.context)}%")
        }
        Text(fields.joinToString(" · "), color = Color.LightGray)
        if (s.flag("AOD weather")) {
            val w by reading(s.value("city"), 900000) { weather(s) }
            w?.getOrNull()?.let { Text(it.label, color = Color.LightGray) }
        }
        if (s.flag("AOD badges") && waiting.isNotEmpty())
            Row {
                waiting.forEach { n ->
                    val icon =
                        remember(n.packageName) {
                            runCatching {
                                n.notification.smallIcon.loadDrawable(s.context)?.let {
                                    androidx.core.graphics.drawable.DrawableCompat.wrap(it)
                                }
                            }
                                .getOrNull()
                        }
                    icon?.let {
                        Image(
                            remember(it) { it.toBitmap(32, 32).asImageBitmap() },
                            appLabel(s, n.packageName),
                            Modifier.size(20.dp),
                        )
                    }
                }
            }
    }
}

@androidx.annotation.RequiresApi(33)
@Composable
private fun AnimatedBackdrop(
    kind: String,
    background: Color,
    accent: Color,
    phase: Float,
    parallax: Float,
    modifier: Modifier,
) {
    val shader = remember {
        android.graphics.RuntimeShader(
            """
            uniform float2 bounds;
            uniform float phase, offset, metallic;
            layout(color) uniform half4 background;
            layout(color) uniform half4 tint;
            half4 main(float2 pixel) {
                float2 uv = (pixel + float2(offset, 0.0)) / max(bounds.y, 1.0);
                float angle = 6.283185 * phase;
                float wave = uv.y + 0.13 * sin(uv.x * 4.0 + angle) + 0.07 * cos(uv.x * 6.0 - angle);
                float clay = 0.5 + 0.5 * sin(wave * 12.0);
                float metal = pow(0.5 + 0.5 * cos((uv.x + wave) * 9.0 + angle), 4.0);
                float silk = 0.5 + 0.5 * sin(wave * 25.0 + 2.0 * sin(uv.x * 5.0 + angle));
            float field = metallic < 0.0 ? silk : mix(clay, metal, metallic);
            return mix(background, tint, half(0.08 + 0.32 * field));
            }
            """
                .trimIndent(),
        )
    }
    val brush = remember(shader) { ShaderBrush(shader) }
    Canvas(modifier.fillMaxSize()) {
        shader.setFloatUniform("bounds", size.width, size.height)
        shader.setFloatUniform("phase", phase)
        shader.setFloatUniform("offset", parallax)
        shader.setFloatUniform(
            "metallic",
            when (kind) {
                "Silk" -> -1f
                "Soft metal" -> 1f
                else -> 0f
            },
        )
        shader.setColorUniform("background", background.toArgb())
        shader.setColorUniform(
            "tint",
            if (kind == "Soft metal") Color(0xff889299).toArgb() else accent.toArgb(),
        )
        drawRect(brush)
    }
}
