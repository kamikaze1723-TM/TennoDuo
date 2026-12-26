<h1 align="center">TennoDuo</h1>

<p align="center">
  Customize the back screen and buttons of the Xiaomi 17 Pro and 18 Pro.<br>
  Powered by Shizuku, no root.
</p>

<p align="center">
  <strong><a href="../../releases/latest">Download the APK</a></strong> · <a href="README.md">Français</a> · <a href="LICENSE">GPLv3</a>
</p>

> [!NOTE]
> TennoDuo is a **version modified by TennoCore (December 2026)** of [Xiaomi Action Remapper 0.3.4](https://github.com/nezorflame/Xiaomi-Action-Remapper) by nezorflame, itself based on [Xiaomi-AI-Button-Remapper](https://github.com/migwynkriid13/Xiaomi-AI-Button-Remapper). Same license: GPLv3.
>
> Unofficial project, not affiliated with Xiaomi.

## Phones

| Phone | Back screen | AI button | Volume and power |
| --- | --- | --- | --- |
| Xiaomi 17 Pro, 17 Pro Max | yes | — | yes |
| Xiaomi 18 Pro, 18 Pro Max | yes | yes | yes |
| Other phones, Android 11 and up | — | — | volume; power untested |

The app detects what the phone has and only shows useful options: **Settings → My phone**. Does your model have a second screen or an extra button? Test it on that page, tap **Copy the report** and paste it into an [issue](../../issues).

## Features

**Back screen**
- Wallpapers: photos, GIFs, videos, gradients, animated backgrounds and [HTML pages](docs/fonds-html.md) (guide in French), with adjustments.
- Clock: 7 faces, with position, size, font and colors.
- Free elements: texts, gauges and images you place with a finger.
- Panels: music, notifications, controls, apps, [connected cards](docs/rear-dashboard.md).
- Themes to save and share.
- Charging animation, moving an app to the back, Xiaomi Camera.

**Buttons**
- AI and volume buttons: single, double, triple or long press.
- Power button: double or triple press. Android always keeps its normal action.
- Over 150 actions, action sequences and app profiles.

**App**
- French, English, Spanish and German, plus your own languages as `.json` files: **Settings → Language → Export the template**.

## Install

1. Install the [APK](../../releases/latest).
2. Install and start [Shizuku](https://shizuku.rikka.app/guide/setup/#start-via-wireless-debugging) with wireless debugging.
3. Open TennoDuo and allow Shizuku.
4. For the volume and power buttons, turn on TennoDuo in accessibility: **Settings → Permissions → Accessibility service**. If it is grayed out: App info → ⋮ → **Allow restricted settings**.

Start Shizuku again after restarting the phone. Do not run TennoDuo and Xiaomi Action Remapper together. Before uninstalling, bring back any app from the back screen and set **Stays lit for** to **As set**.

## Privacy

No analytics, no ads. When opened, the app asks GitHub if a new version exists. Otherwise it only goes online for what you turn on: weather (Open-Meteo), lyrics (LRCLIB), connected cards, HTTP actions and HTML pages you allow. The accessibility service recognizes the buttons and runs your actions; what you type is not recorded.

## Build

JDK 21, Android SDK 37, NDK 28.2.13676358 and CMake 3.22.1.

```
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

## License

[GPLv3](LICENSE). Credits and third-party licenses: [THIRD_PARTY.md](THIRD_PARTY.md).
