<h1 align="center">TennoDuo</h1>

<p align="center">
  Personnalisez l’écran arrière et les boutons des Xiaomi 17 Pro et 18 Pro.<br>
  Avec ou sans Shizuku, sans root.
</p>

<p align="center">
  <strong><a href="../../releases/latest">Télécharger l’APK</a></strong> · <a href="README.en.md">English</a> · <a href="LICENSE">GPLv3</a>
</p>

> [!NOTE]
> TennoDuo est une **version modifiée par TennoCore (décembre 2026)** de [Xiaomi Action Remapper 0.3.4](https://github.com/nezorflame/Xiaomi-Action-Remapper) de nezorflame, lui-même issu de [Xiaomi-AI-Button-Remapper](https://github.com/migwynkriid13/Xiaomi-AI-Button-Remapper). Même licence : GPLv3.
>
> Projet non officiel, sans lien avec Xiaomi.

## Téléphones

| Téléphone | Écran arrière | Bouton IA | Volume et allumage |
| --- | --- | --- | --- |
| Xiaomi 17 Pro, 17 Pro Max | oui | — | oui |
| Xiaomi 18 Pro, 18 Pro Max | oui | oui | oui |
| Autres téléphones, Android 11 et plus | — | — | volume ; allumage à tester |

L’app détecte ce que le téléphone possède et n’affiche que les options utiles : **Réglages → Mon téléphone**. Votre modèle a un deuxième écran ou un bouton en plus ? Testez-le sur cette page, touchez **Copier le rapport** et collez-le dans un [ticket](../../issues).

## Fonctions

**Écran arrière**
- Fonds : photos, GIF, vidéos, dégradés, fonds animés et [pages HTML](docs/fonds-html.md), avec retouches (luminosité, couleurs, flou, vignette).
- Horloge : 7 cadrans, position, taille, police et couleurs au choix.
- Éléments libres : textes, jauges et images à placer au doigt.
- Panneaux : musique, notifications, commandes, apps, [cartes connectées](docs/rear-dashboard.md).
- Thèmes à enregistrer et partager.
- Animation de charge, transfert d’une app vers l’arrière, appareil photo Xiaomi.

**Boutons**
- Bouton IA et volume : appui simple, double, triple ou long.
- Allumage : appui double ou triple. Android garde toujours son action normale.
- Plus de 150 actions, des suites d’actions et des profils par app.

**App**
- Français, anglais, espagnol et allemand, plus [vos propres langues](#ajouter-une-langue) en `.json`.
- Couleur, mode sombre ou noir complet, arrondis et taille du texte.

## Installation

1. Installez l’[APK](../../releases/latest).
2. Installez et démarrez [Shizuku](https://shizuku.rikka.app/guide/setup/#start-via-wireless-debugging) avec le débogage sans fil.
3. Ouvrez TennoDuo et autorisez Shizuku.
4. Pour les boutons de volume et d’allumage, activez TennoDuo dans l’accessibilité : **Réglages → Autorisations → Service d’accessibilité**. Si l’option est grisée : Infos sur l’app → ⋮ → **Autoriser les paramètres restreints**.

### Sans Shizuku (Android 16 ou plus récent)

TennoDuo peut démarrer lui-même son service, par le débogage sans fil du téléphone. Si Shizuku tourne déjà, l’app continue de l’utiliser.

1. Connectez-vous à un Wi-Fi, puis activez **Débogage USB** et **Débogage sans fil** dans les options pour les développeurs. Sur Xiaomi, activez aussi **Débogage USB (paramètres de sécurité)**.
2. Dans TennoDuo : **Activer sans Shizuku → Commencer**.
3. Ouvrez **Débogage sans fil → Associer l’appareil avec un code** et tapez le code dans la notification de TennoDuo, sans fermer la fenêtre.

L’association se fait une seule fois. Le service n’accepte que TennoDuo et ne se connecte qu’au téléphone lui-même.

Après un redémarrage du téléphone, relancez Shizuku, ou touchez **Démarrer** dans TennoDuo avec le débogage sans fil activé. N’utilisez pas TennoDuo et Xiaomi Action Remapper en même temps : les deux se disputeraient le bouton IA et l’écran arrière.

Avant de désinstaller, ramenez toute app affichée à l’arrière et remettez la durée d’éclairage sur « Par défaut » pour rendre ses réglages à Xiaomi.

## Vie privée

L’app ne collecte rien et n’a ni statistiques ni publicité. À l’ouverture, elle demande à GitHub s’il existe une nouvelle version. Sinon, elle se connecte à Internet seulement pour ce que vous activez : météo (Open-Meteo), paroles (LRCLIB), cartes connectées, actions HTTP et pages HTML autorisées. Le service d’accessibilité sert à reconnaître les boutons et à exécuter vos actions ; ce que vous tapez n’est pas enregistré.

## Ajouter une langue

**Réglages → Langue → Exporter le modèle**, traduisez le fichier, puis **Importer une langue**.

- `code` : `it`, `pl`, `pt-BR`… Le code d’une langue déjà présente corrige ses textes.
- `textes`, `ecrans`, `pluriels` : traduisez seulement la valeur, à droite des `:`.
- Gardez les repères `{0}`, `%1$s`, `%d`, `%%` et `\n`. Un texte dont les repères ont changé est ignoré ; un texte absent s’affiche en anglais.
- Facultatif : `heures` (24 noms), `minutes` (60 noms) et `heure` (`"{h} e {m}"`) pour le cadran « En lettres ».

## Compiler

Il faut un JDK 21, le SDK Android 37, le NDK 28.2.13676358 et CMake 3.22.1.

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

Sur GitHub, chaque envoi sur `main` compile un APK de test (**Actions → Vérifier et compiler**). Un tag `v…` publie l’APK signé.

## Licence

[GPLv3](LICENSE). Crédits et licences des projets utilisés : [THIRD_PARTY.md](THIRD_PARTY.md).
