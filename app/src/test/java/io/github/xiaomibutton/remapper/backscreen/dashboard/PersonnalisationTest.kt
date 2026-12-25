package io.github.xiaomibutton.remapper.backscreen.dashboard

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonnalisationTest {
    @Test
    fun litLesReglagesDeclaresParUnePage() {
        val options =
            FondsHtml.lireOptions(
                """
                <meta charset="utf-8">
                <!-- <meta name="ecran-option" content="ignoree | texte | Ignorée | x"> -->
                <meta name="ecran-option" content="accent | couleur | Couleur | #ff0000">
                <meta content='vitesse|curseur|Vitesse|1|0.2|3' name='ecran-option'>
                <meta name="ecran-option" content="titre | texte | Texte de l'écran | ">
                <meta name="ecran-option" content="x y | texte | Clé invalide | a">
                <meta name="ecran-option" content="z | script | Type inconnu | a">
                """,
            )
        assertEquals(listOf("accent", "vitesse", "titre"), options.map { it.cle })
        assertEquals(listOf("0.2", "3"), options[1].extras)
        assertEquals("Texte de l'écran", options[2].libelle)
    }

    @Test
    fun refuseLesCheminsHorsDuDossier() {
        val dossier = File(System.getProperty("java.io.tmpdir"), "fond-test").apply { mkdirs() }
        assertTrue(FondsHtml.sousDossier(dossier, "img/a.png").path.endsWith("a.png"))
        for (chemin in listOf("../a", "img/../../a", ".fond", "")) {
            assertTrue(chemin, runCatching { FondsHtml.sousDossier(dossier, chemin) }.isFailure)
        }
    }

    @Test
    fun ecritLHeureEnLettres() {
        assertEquals("minuit", heureEnLettres(0, 0))
        assertEquals("midi trente", heureEnLettres(12, 30))
        assertEquals("une heure une", heureEnLettres(1, 1))
        assertEquals("vingt et une heures cinquante-neuf", heureEnLettres(21, 59))
        assertEquals("huit heures vingt et une", heureEnLettres(8, 21))
    }

    @Test
    fun remplaceLesVariablesConnues() {
        val valeurs = mapOf("heure" to "10:42", "format:HH" to "10")
        assertEquals("Il est 10:42 {inconnu} 10", remplir("Il est {heure} {inconnu} {format:HH}", valeurs::get))
    }
}
