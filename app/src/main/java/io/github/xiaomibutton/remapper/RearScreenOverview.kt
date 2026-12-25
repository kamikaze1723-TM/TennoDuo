package io.github.xiaomibutton.remapper

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.backscreen.core.isRearScreenPlatform
import io.github.xiaomibutton.remapper.backscreen.dashboard.DashboardEditor
import io.github.xiaomibutton.remapper.backscreen.dashboard.OngletArriere
import io.github.xiaomibutton.remapper.backscreen.ui.Feature

@Composable
internal fun RearScreenOverview(
    modifier: Modifier = Modifier,
    demande: OngletArriere? = null,
    servie: () -> Unit = {},
    open: (Feature, Int) -> Unit,
) {
    val model = xiaomi18ModelLabel(Build.MODEL, Build.DEVICE) ?: xiaomi17ModelLabel(Build.MODEL, Build.DEVICE)
    if (isRearScreenPlatform()) DashboardEditor(modifier, model, demande, servie, open)
    else Column(modifier.fillMaxSize()) { BackScreenHero(model) }
}

@Composable
private fun BackScreenHero(model: String?) {
    val mirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    Panel {
        Box(Modifier.fillMaxWidth().background(Color(0xFF2B100A)), contentAlignment = Alignment.CenterStart) {
            Spacer(Modifier.fillMaxWidth().aspectRatio(2.25f))
            Box(Modifier.matchParentSize().graphicsLayer { scaleX = if (mirrored) -1f else 1f }) {
                Image(
                    painter = painterResource(R.drawable.back_screen_hero),
                    contentDescription = tr("Un téléphone posé face contre table, avec l’horloge et le fond de l’app sur son écran arrière"),
                    modifier = Modifier.matchParentSize(),
                    alignment = AbsoluteAlignment.CenterRight,
                    contentScale = ContentScale.Crop
                )
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to Color(0xE6230D08), 0.37f to Color(0x7A230D08), 0.60f to Color.Transparent
                )))
            }
            Column(
                Modifier.fillMaxWidth(.49f).heightIn(min = 158.dp)
                    .padding(start = 20.dp, end = 6.dp, top = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterVertically)
            ) {
                if (model != null) Text(model, style = MaterialTheme.typography.labelLarge, color = Color(0xFFFFDBCA))
                Text(tr("Écran arrière"), Modifier.semantics { heading() }, color = Color(0xFFFFF8F4),
                    style = MaterialTheme.typography.headlineLarge)
                        Text(
                            tr("Nécessite Android 15 ou plus récent"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFFFDBCA))
            }
        }
    }
}
