package io.github.xiaomibutton.remapper.runtime

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Test

class VeilleAlimentationTest {
    @Test
    fun trouveLesPeripheriquesAvecLaToucheAllumage() {
        val sortie =
            """
            add device 1: /dev/input/event3
              name:     "touchpanel"
              events:
                KEY (0001): 014a
                ABS (0003): 0074  : value 0, min 0, max 255, fuzz 0, flat 0, resolution 0
              input props:
                INPUT_PROP_DIRECT
            add device 2: /dev/input/event1
              name:     "gpio-keys"
              events:
                KEY (0001): 0073  02b1
                SW  (0005): 0000
            add device 3: /dev/input/event0
              name:     "pmic_pwrkey"
              events:
                KEY (0001): 0072  0074
              input props:
                <none>
            add device 4: /dev/input/event7
              name:     "autre"
              events:
                KEY (0001): 0001  0002  0003  0004
                            0072  0073  0074  0075
                LED (0011): 0074
            """.trimIndent()
        assertEquals(listOf("/dev/input/event0", "/dev/input/event7"), VeilleAlimentation.peripheriques(sortie))
    }

    @Test
    fun decodeSeulementLesAppuisDuBouton() {
        fun evenement(type: Int, code: Int, valeur: Int) =
            ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putLong(12).putLong(34)
                .putShort(type.toShort()).putShort(code.toShort()).putInt(valeur).array()
        val flux = evenement(1, 116, 1) + evenement(0, 0, 0) + evenement(1, 114, 1) + evenement(1, 116, 0) + byteArrayOf(1, 2)
        val recus = ArrayList<Int>()
        VeilleAlimentation.evenements(ByteArrayInputStream(flux)) { recus += it }
        assertEquals(listOf(1, 0), recus)
    }
}
