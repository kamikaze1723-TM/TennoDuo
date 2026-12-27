# License and third-party material

TennoDuo is a modified version of [Xiaomi Action Remapper 0.3.4](https://github.com/nezorflame/Xiaomi-Action-Remapper) by nezorflame, itself based on [Xiaomi-AI-Button-Remapper](https://github.com/migwynkriid13/Xiaomi-AI-Button-Remapper). Modified by TennoCore, December 2026.

TennoDuo is licensed as a whole under the GNU General Public License, version 3. See [LICENSE](LICENSE). This repository contains the corresponding source and build instructions for the released APKs.

| Component | Use and terms |
| --- | --- |
| [AndroidX](https://android.googlesource.com/platform/frameworks/support/), [Kotlin](https://github.com/JetBrains/kotlin), [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) | Compose, Material 3, Activity, DataStore and coroutine runtime. Apache License 2.0. [License text](third-party/Apache-2.0.txt). |
| [Shizuku API and provider](https://github.com/RikkaApps/Shizuku-API) | Starts the raw input helper and runs bounded rear display commands with the user's authorization. MIT, copyright RikkaW. [Full notice](third-party/Shizuku-API-LICENSE.txt). |
| [Mi Back Screen](https://github.com/totallynotkasai/mi-back-screen/tree/842d0ca875a16b568d931785e80fd47f1cd10208) | Rear display runtime, controls, and tests adapted from Andrew Worgan's MIT-licensed project, including the four-model [compatibility patch](https://github.com/totallynotkasai/mi-back-screen/pull/3). [Full notice](third-party/Mi-Back-Screen-LICENSE.txt). |
| [Material Components for Android](https://github.com/material-components/material-components-android) | Rear display settings controls and dialogs. Apache License 2.0. [License text](third-party/Apache-2.0.txt). |
| [LLVM libc++](https://libcxx.llvm.org/) | Android NDK C++ runtime for the raw input helper. Apache License 2.0 with LLVM exceptions. [Notices](third-party/LLVM-LICENSE.txt). |
| [Google Material Icons](https://github.com/google/material-design-icons) | Selected Material Icons Round paths distributed as Android vector drawables. Copyright Google LLC. Apache License 2.0. [License text](third-party/Apache-2.0.txt). |
| [Gradle](https://github.com/gradle/gradle/tree/v9.3.1) | Official wrapper scripts and JAR from Gradle 9.3.1. Apache License 2.0. Wrapper scripts retain their copyright headers. |
| [JUnit 4](https://github.com/junit-team/junit4), [JSON-java](https://github.com/stleary/JSON-java) | JVM tests only. JUnit uses EPL 1.0. JSON-java licensing is available in the linked upstream project. |

## Implementation references

The mode without Shizuku was written for this project. It follows the design of [Shizuku](https://github.com/RikkaApps/Shizuku) (Apache License 2.0) for pairing with the phone's own wireless debugging, starting a service with app_process and handing its binder to the app, and implements the interface of the Shizuku API listed above. Its SPAKE2 code follows the algorithm and constants of [BoringSSL](https://boringssl.googlesource.com/boringssl/) (Apache License 2.0). [License text](third-party/Apache-2.0.txt). TennoDuo is not affiliated with Shizuku.

Button Mapper and Key Mapper document app and shortcut actions, multi-press and hold gestures, timing and vibration. Those settings informed this app's action picker, gesture controls and backups. The interface and launcher icon are original. [Button Mapper](https://buttonmapper.app/) · [Key Mapper user guide](https://keymapper.app/user-guide/keymaps/)

Key Mapper's Expert mode informed the raw input approach. This project's bounded input helper uses Linux evdev and uinput APIs with a Shizuku UserService. The picker uses Android PackageManager activity icons and LauncherApps shortcut icons. Installed apps supply their artwork at runtime. [Key Mapper Expert mode](https://keymapper.app/user-guide/expert-mode/) · [Application icons](https://github.com/keymapperorg/KeyMapper/blob/8073a40dd548c29f70105022224a6ed1db4a18ae/system/src/main/java/io/github/sds100/keymapper/system/apps/AndroidPackageManagerAdapter.kt#L416-L427) · [Shortcut provider icons](https://github.com/keymapperorg/KeyMapper/blob/8073a40dd548c29f70105022224a6ed1db4a18ae/system/src/main/java/io/github/sds100/keymapper/system/apps/AndroidAppShortcutAdapter.kt#L124-L134)

The [Nothing Button Remapper v2.2 README](https://github.com/THE-TECH-CHANGER/NothingButtonRemapper/tree/70b120accadb8f2056e7d52146a5676ba694db2c) and [Key Mapper's constraint documentation](https://keymapper.app/user-guide/constraints/) informed the profile and condition options. These settings and their Compose screens were implemented for this project.

Xiaomi, HyperOS and Android are names of their respective owners. This is an independent community project.
