package io.github.xiaomibutton.remapper

import io.github.xiaomibutton.remapper.backscreen.dashboard.heureEnLettres
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class LangueTest {
    private val traduites = Langue.DISPONIBLES.keys - Langue.FRANCAIS
    private val place = Regex("""\{\d\}""")

    @Test
    fun chaqueLangueTraduitLesMemesTextesAvecLesMemesValeurs() {
        val reference = Langue.table("en").keys
        assertTrue(reference.size > 1400)
        for (code in traduites) {
            val table = Langue.table(code)
            assertEquals(code, reference, table.keys)
            for ((francais, traduit) in table) {
                assertTrue("$code : $francais", traduit.isNotBlank())
                assertEquals(
                    "$code : $francais",
                    place.findAll(francais).map { it.value }.sorted().toList(),
                    place.findAll(traduit).map { it.value }.sorted().toList())
            }
        }
    }

    @Test
    fun remplaceLesValeursDansLOrdreDeLaLangue() {
        assertEquals("Étape 2 : non", Langue.avec("fr") { tr("Étape {0} : {1}", 2, "non") })
        assertEquals("Schritt 2: nein", Langue.avec("de") { tr("Étape {0} : {1}", 2, "nein") })
        assertEquals("inconnu {0}", Langue.avec("es") { tr("inconnu {0}") })
        // Une valeur qui ressemble à un emplacement n’est pas remplacée à son tour.
        assertEquals("Step {1}: x", Langue.avec("en") { tr("Étape {0} : {1}", "{1}", "x") })
    }

    @Test
    fun leCatalogueSuitLaLangueEtGardeSesIdentifiants() {
        val francais = Langue.avec("fr") { ActionLibrary.actions }
        for (code in traduites) {
            val autre = Langue.avec(code) { ActionLibrary.actions }
            assertEquals(francais.map { it.id }, autre.map { it.id })
            assertTrue(francais.zip(autre).count { (a, b) -> a.title == b.title } < 6)
        }
        assertEquals("WLAN umschalten", Langue.avec("de") { ActionLibrary.find("radio.wifi.toggle")!!.title })
        assertEquals("Toggle Wi-Fi", Langue.avec("en") { ActionLibrary.find("radio.wifi.toggle")!!.title })
        assertEquals("Basculer le Wi-Fi", Langue.avec("en") { ActionLibrary.source("radio.wifi.toggle")!!.title })
        assertEquals("Doppelt drücken", Langue.avec("de") { GestureSlot.DOUBLE.title })
    }

    @Test
    fun unNomEnregistreSuitLaLangueSaufSIlEstPersonnel() {
        Langue.avec("en") {
            assertEquals("Next track", ActionLibrary.libelle("media.next", "Piste suivante"))
            assertEquals("Ma piste", ActionLibrary.libelle("media.next", "Ma piste"))
        }
    }

    @Test
    fun ditLHeureDansChaqueLangue() {
        assertEquals("vingt et une heures trente", Langue.avec("fr") { heureEnLettres(21, 30) })
        assertEquals("nine thirty", Langue.avec("en") { heureEnLettres(21, 30) })
        assertEquals("five oh five", Langue.avec("en") { heureEnLettres(5, 5) })
        assertEquals("las nueve y media", Langue.avec("es") { heureEnLettres(21, 30) })
        assertEquals("la una y cuarto", Langue.avec("es") { heureEnLettres(13, 15) })
        assertEquals("einundzwanzig Uhr dreißig", Langue.avec("de") { heureEnLettres(21, 30) })
        assertEquals("siebzehn Uhr einundvierzig", Langue.avec("de") { heureEnLettres(17, 41) })
    }

    /** Tout texte marqué dans le code doit exister dans les fichiers de langue. */
    @Test
    fun aucunTexteDuCodeNEstOublie() {
        val sources = File(System.getProperty("sources") ?: "src/main/java")
        assertTrue(sources.isDirectory)
        val connus = Langue.table("en").keys
        val simple = Regex("""\btr\("((?:[^"\\$]|\\.)*)"""")
        val oublies =
            sources.walkTopDown().filter { it.extension == "kt" }
                .flatMap { f -> simple.findAll(f.readText()).map { it.groupValues[1] } }
                .map { it.replace("\\n", "\n").replace("\\\"", "\"") }
                .filter { it !in connus }
                .toSet()
        assertEquals(emptySet<String>(), oublies)
    }
}
