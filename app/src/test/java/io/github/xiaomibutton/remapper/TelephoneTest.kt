package io.github.xiaomibutton.remapper

import io.github.xiaomibutton.remapper.runtime.EssaiTouches
import io.github.xiaomibutton.remapper.runtime.VeilleAlimentation
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TelephoneTest {
    private fun tel(
        marque: String, modele: String, appareil: String = "", arriere: Boolean = false, ia: Boolean = false,
        autres: List<EcranVu> = emptyList(), pliable: Boolean = false, tout: Boolean = false,
    ) = Telephone.evaluer(marque, marque, modele, appareil, arriere, ia, autres, pliable, tout)

    @Test fun lesXiaomiConnusGardentToutCeQuIlsAvaient() {
        val pro18 = tel("Xiaomi", "2609BPN61G")
        assertTrue(pro18.ecranArriere && pro18.boutonIa)
        assertEquals("Xiaomi 18 Pro", pro18.nom)
        val pro17 = tel("Xiaomi", "2509FPN0BC")
        assertTrue(pro17.ecranArriere)
        assertFalse(pro17.boutonIa)
        assertFalse("un 17 Pro n’a pas de bouton IA", tel("Xiaomi", "2509FPN0BC", tout = true).boutonIa)
    }

    @Test fun unModeleInconnuEstJugeSurCeQuIlPossede() {
        assertTrue(tel("Xiaomi", "inconnu", arriere = true).ecranArriere)
        assertTrue(tel("Xiaomi", "inconnu", ia = true).boutonIa)
        val pixel = tel("google", "Pixel 11")
        assertTrue(pixel.boutonsSeuls)
        assertEquals("Pixel 11", pixel.nom)
        assertEquals(Famille.PIXEL, pixel.famille)
    }

    @Test fun unDeuxiemeEcranInconnuEstSignaleSansEtrePromis() {
        val honor = tel("HONOR", "ABC-AN00", autres = listOf(EcranVu(2, 400, 400, "rear")))
        assertFalse(honor.ecranArriere)
        assertEquals(1, honor.autresEcrans.size)
        assertTrue(honor.famille.boutonEnPlus)
    }

    @Test fun toutAfficherOuvreToutesLesOptions() {
        val t = tel("Fairphone", "FP6", tout = true)
        assertTrue(t.ecranArriere && t.boutonIa)
        assertEquals(Famille.AUTRE, t.famille)
    }

    @Test fun reconnaitLesMarquesQuelleQueSoitLaCasse() {
        assertEquals(Famille.XIAOMI, Famille.de("POCO", "Xiaomi"))
        assertEquals(Famille.SAMSUNG, Famille.de("samsung", "samsung"))
        assertEquals(Famille.NOTHING, Famille.de("CMF", "Nothing"))
        assertEquals(Famille.ONEPLUS_OPPO, Famille.de("OnePlus", "OnePlus"))
        assertEquals(Famille.AUTRE, Famille.de("", ""))
    }

    private val entrees =
        """
        |add device 1: /dev/input/event4
        |  bus:      0000
        |  name:     "touchscreen"
        |  events:
        |    KEY (0001): 02b1  0074
        |  input props:
        |    INPUT_PROP_DIRECT
        |add device 2: /dev/input/event1
        |  name:     "gpio-keys"
        |  events:
        |    KEY (0001): 0073  02b1
        |    SW  (0005): 0000
        |  input props:
        |    <none>
        |add device 3: /dev/input/event0
        |  name:     "pmic_pwrkey"
        |  events:
        |    KEY (0001): 0072  0074
        |  input props:
        |    <none>
        """.trimMargin()

    @Test fun neChercheLeBoutonIaQueSurLesBoutonsPhysiques() {
        assertTrue(Telephone.annonceIa(entrees))
        assertFalse(Telephone.annonceIa(entrees.replace("0073  02b1", "0073")))
        assertFalse(Telephone.annonceIa(""))
    }

    @Test fun leTestIgnoreLEcranTactile() {
        assertEquals(
            listOf("gpio-keys" to "/dev/input/event1", "pmic_pwrkey" to "/dev/input/event0"),
            EssaiTouches.boutonsPhysiques(entrees))
        assertEquals("- gpio-keys: 0073 02b1\n- pmic_pwrkey: 0072 0074", Detection.resumeTouches(entrees))
    }

    @Test fun decodeChaqueToucheAvecSonCode() {
        val b = ByteBuffer.allocate(72).order(ByteOrder.LITTLE_ENDIAN)
        fun evenement(i: Int, type: Int, code: Int, valeur: Int) {
            b.putShort(i * 24 + 16, type.toShort()).putShort(i * 24 + 18, code.toShort()).putInt(i * 24 + 20, valeur)
        }
        evenement(0, 1, 689, 1)
        evenement(1, 0, 0, 0)
        evenement(2, 1, 116, 0)
        val vus = ArrayList<Pair<Int, Int>>()
        VeilleAlimentation.toutesTouches(ByteArrayInputStream(b.array())) { c, v -> vus += c to v }
        assertEquals(listOf(689 to 1, 116 to 0), vus)
    }
}
