package io.github.xiaomibutton.remapper

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.xiaomibutton.remapper.runtime.ButtonAccessibilityService
import io.github.xiaomibutton.remapper.runtime.EssaiTouches
import io.github.xiaomibutton.remapper.runtime.RuntimeStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class Etat { OUI, A_TESTER, NON }

/** Une phrase pour l’accueil et le haut de la page. */
internal fun resumeTelephone(t: Telephone): String =
    when {
        t.ecranArriere && t.boutonIa -> tr("Écran arrière, bouton IA, volume et allumage")
        t.ecranArriere -> tr("Écran arrière, volume et allumage")
        t.boutonIa -> tr("Bouton IA, volume et allumage")
        else -> tr("Boutons de volume et d’allumage")
    }

@Composable
private fun LignePossible(titre: String, detail: String, etat: Etat, icone: Int) {
    val c = MaterialTheme.colorScheme
    SettingRow(
        titre, detail, icon = icone,
        trailing = {
            Text(
                when (etat) {
                    Etat.OUI -> tr("Oui")
                    Etat.A_TESTER -> tr("À tester")
                    Etat.NON -> tr("Non")
                },
                Modifier.clip(CircleShape)
                    .background(
                        when (etat) {
                            Etat.OUI -> c.primaryContainer
                            Etat.A_TESTER -> c.tertiaryContainer
                            Etat.NON -> c.surfaceContainerHigh
                        })
                    .padding(horizontal = 11.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color =
                    when (etat) {
                        Etat.OUI -> c.onPrimaryContainer
                        Etat.A_TESTER -> c.onTertiaryContainer
                        Etat.NON -> c.onSurfaceVariant
                    })
        })
}

/** Ce que ce téléphone permet, pourquoi, et de quoi aider à le prendre en charge. */
@Composable
internal fun PageTelephone(status: RuntimeStatus, version: String?) {
    val context = LocalContext.current
    val portee = rememberCoroutineScope()
    val detecte by Detection.telephone.collectAsState()
    val t = detecte ?: remember { Detection.lire(context) }
    // Un écran externe peut apparaître ou disparaître quand un pliable s’ouvre.
    LaunchedEffect(Unit) { Detection.actualiser(context) }
    val touches = remember { mutableStateListOf<String>() }

    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(t.nom, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onBackground)
        QuietText(resumeTelephone(t))
    }
    Panel {
        LignePossible(
            tr("Écran arrière"),
            when {
                t.ecranArriere -> tr("Fonds, horloges, éléments, panneaux et thèmes")
                t.autresEcrans.isNotEmpty() ->
                    t.autresEcrans.first().let {
                        tr("Un deuxième écran de {0} × {1} est détecté, mais l’app ne le gère pas encore. Envoyez le rapport pour aider.", it.largeur, it.hauteur)
                    }
                t.pliable -> tr("Téléphone pliable : son écran externe n’est pas encore géré.")
                else -> tr("Aucun écran arrière détecté")
            },
            when {
                t.ecranArriere -> Etat.OUI
                t.autresEcrans.isNotEmpty() || t.pliable -> Etat.A_TESTER
                else -> Etat.NON
            },
            R.drawable.rear_ic_tile)
        RowDivider(start = 68)
        LignePossible(
            if (t.boutonIa) tr("Bouton IA") else tr("Bouton en plus"),
            when {
                t.boutonIa -> tr("Appui simple, double, triple ou long")
                t.famille.boutonEnPlus -> tr("Certains modèles de cette marque ont un bouton en plus. Testez-le plus bas, puis envoyez le rapport.")
                else -> tr("Aucun bouton en plus connu pour ce modèle")
            },
            when {
                t.boutonIa -> Etat.OUI
                t.famille.boutonEnPlus -> Etat.A_TESTER
                else -> Etat.NON
            },
            R.drawable.action_touch_app)
        RowDivider(start = 68)
        LignePossible(
            tr("Boutons de volume"),
            if (status.accessibilityConnected) tr("Prêts : le service d’accessibilité est actif") else tr("Il faut activer le service d’accessibilité"),
            Etat.OUI,
            R.drawable.action_volume_up)
        RowDivider(start = 68)
        LignePossible(
            tr("Bouton d’allumage"),
            (if (status.shizukuAuthorized) tr("Appui double ou triple") else tr("Appui double ou triple, avec Shizuku")) +
                if (t.famille == Famille.XIAOMI) "" else "\n" + conflitAllumage(t.famille),
            if (t.famille == Famille.XIAOMI) Etat.OUI else Etat.A_TESTER,
            R.drawable.action_power_settings_new)
    }

    GroupTitle(tr("Tester une touche"))
    TestTouches(status, touches)

    GroupTitle(tr("Aider à prendre en charge ce modèle"))
    var rapport by rememberSaveable { mutableStateOf("") }
    var copie by remember { mutableStateOf(false) }
    Panel {
        SettingRow(
            tr("Copier le rapport"),
            if (copie) tr("Copié. Collez-le dans un ticket sur GitHub ou envoyez-le au développeur.")
            else tr("Modèle, version d’Android, écrans et touches testées. Aucun numéro de série ni compte."),
            {
                portee.launch {
                    rapport = Detection.rapport(context, version, status, touches.toList())
                    copie = runCatching {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("TennoDuo", rapport))
                    }.isSuccess
                }
            },
            icon = R.drawable.action_content_paste)
        if (rapport.isNotEmpty())
            SelectionContainer { QuietText(rapport, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) }
    }

    Panel {
        var tout by remember { mutableStateOf(Detection.toutAfficher(context)) }
        SettingRow(
            tr("Afficher toutes les options"),
            tr("À utiliser si la détection se trompe. Une option absente de ce téléphone s’affichera sans fonctionner."),
            {
                tout = !tout
                Detection.toutAfficher(context, tout)
            },
            checked = tout,
            trailing = { Switch(tout, onCheckedChange = null) })
    }
}

@Composable
private fun TestTouches(status: RuntimeStatus, touches: MutableList<String>) {
    val context = LocalContext.current
    var actif by remember { mutableStateOf(false) }
    // Le test s’arrête seul, et dès qu’on quitte la page : le reste du temps, l’app ne lit pas les autres touches.
    if (actif)
        DisposableEffect(status.shizukuAuthorized) {
            val essai = EssaiTouches(status.shizukuAuthorized) { if (it !in touches) touches += it }
            essai.demarrer()
            onDispose { essai.arreter() }
        }
    LaunchedEffect(actif) {
        if (actif) {
            delay(DUREE_ESSAI)
            actif = false
        }
    }
    val possible = status.accessibilityConnected || status.shizukuAuthorized
    Panel {
        SettingRow(
            if (actif) tr("Appuyez sur la touche à tester") else tr("Voir quelle touche l’app reçoit"),
            when {
                actif -> tr("Les touches gardent leur rôle normal. Le test s’arrête seul après 30 secondes.")
                !possible -> tr("Activez d’abord le service d’accessibilité ou Shizuku.")
                else -> tr("Utile pour un bouton IA, photo ou raccourci que l’app ne connaît pas encore.")
            },
            icon = R.drawable.action_keyboard)
        if (touches.isNotEmpty())
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                touches.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary) }
            }
        else if (actif)
            QuietText(
                tr("Rien ne s’affiche ? Le téléphone garde cette touche pour lui. Réessayez avec Shizuku."),
                Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp))
        if (actif) SecondaryButton(tr("Arrêter le test"), { actif = false }, Modifier.padding(start = 16.dp, bottom = 14.dp))
        else
            PrimaryButton(
                tr("Lancer le test"),
                {
                    touches.clear()
                    actif = true
                },
                Modifier.padding(start = 16.dp, bottom = 14.dp), enabled = possible)
    }
    if (!possible) ActiverAccessibilite(ancien = false)
    else if (status.accessibilityConnected && ButtonAccessibilityService.connected?.filtreTouches == false) ActiverAccessibilite(ancien = true)
}

private const val DUREE_ESSAI = 30_000L
