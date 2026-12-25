package io.github.xiaomibutton.remapper

enum class TriggerCondition(private val titleFr: String) {
    ALWAYS("Toujours"),
    SCREEN_ON("Écran allumé"),
    SCREEN_OFF("Écran éteint"),
    UNLOCKED("Appareil déverrouillé"),
    LOCKED("Appareil verrouillé"),
    MEDIA_PLAYING("Lecture en cours"),
    MEDIA_IDLE("Aucune lecture"),
    WIFI_CONNECTED("Connecté en Wi-Fi"),
    WIFI_DISCONNECTED("Non connecté en Wi-Fi"),
    CHARGING("En charge"),
    NOT_CHARGING("Hors charge"),
    PORTRAIT("Portrait"),
    LANDSCAPE("Paysage"),
    HEADPHONES_CONNECTED("Casque connecté"),
    HEADPHONES_DISCONNECTED("Casque déconnecté");

    val title: String get() = tr(titleFr)
}
