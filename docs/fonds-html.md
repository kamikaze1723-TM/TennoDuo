# Créer un fond d'écran HTML

Un fond HTML est une page web affichée sur l'écran arrière. Dans l'app : **Écran arrière → Fond d'écran → Page HTML**, puis importez un `.html`, un `.zip`, plusieurs fichiers ensemble ou un dossier. L'exemple **Page de départ** contient un modèle commenté.

## Dimensions

| Modèle | Pixels réels | Taille vue par la page à l'échelle automatique (densité 2,75) |
| --- | --- | --- |
| 17 Pro | 904 × 572 | environ 329 × 208 |
| 17 Pro Max, 18 Pro Max | 976 × 596 | environ 355 × 217 |
| 18 Pro | 912 × 596 | environ 332 × 217 |

L'échelle **Pixels réels** donne à la page la taille exacte de la dalle. Utilisez de préférence des unités `vw` et `vh`.

## Ajouter des réglages

Chaque balise crée un réglage dans l'app :

```html
<meta name="ecran-option" content="accent  | couleur      | Couleur principale | #00ffd0">
<meta name="ecran-option" content="vitesse | curseur      | Vitesse            | 1 | 0.2 | 3">
<meta name="ecran-option" content="heure   | interrupteur | Afficher l'heure   | oui">
<meta name="ecran-option" content="titre   | texte        | Titre              | Bonjour">
<meta name="ecran-option" content="style   | choix        | Style              | Doux | Doux, Vif, Néon">
```

La valeur se lit avec `ecran.options.accent` en JavaScript, ou `var(--accent)` en CSS. Un interrupteur vaut `true` ou `false` en JavaScript, 1 ou 0 en CSS.

## Données du téléphone

| Objet | Contenu |
| --- | --- |
| `ecran.batterie` | `{ niveau, charge }` |
| `ecran.musique` | `{ titre, artiste, lecture }`, ou `null` (toujours `null` si le téléphone est verrouillé) |
| `ecran.meteo` | un texte, ou `null` si aucune ville n'est réglée |
| `ecran.allume`, `ecran.verrouille` | `true` ou `false` |
| `ecran.inclinaison` | de -1 à 1, si « Parallaxe à l'inclinaison » est activé |
| `ecran.marges` | `{ gauche, haut, droite, bas }`, la zone des caméras en pixels CSS |

L'événement `ecran` se déclenche à chaque changement :

```js
addEventListener('ecran', () => { document.title = ecran.batterie?.niveau });
```

En CSS : `var(--batterie)`, `var(--marge-gauche)`, `var(--marge-haut)`, `var(--marge-droite)`, `var(--marge-bas)`.

## Limites

- Internet est bloqué tant qu'il n'est pas autorisé pour cette page. Placez polices, images et bibliothèques dans le `.zip`.
- La page n'a accès ni aux fichiers du téléphone, ni à la caméra, au micro ou à la position. Elle ne peut pas commander l'app.
- Les animations s'arrêtent quand l'écran arrière s'assombrit. Le réglage **Images par seconde** réduit la consommation.
- Le son des vidéos est coupé par défaut. 200 Mo et 2 000 fichiers au maximum.
