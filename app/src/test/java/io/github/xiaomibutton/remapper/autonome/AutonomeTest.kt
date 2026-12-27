package io.github.xiaomibutton.remapper.autonome

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutonomeTest {
    private fun hexa(t: String) = t.chunked(2).map { it.toInt(16).toByte() }.toByteArray()

    private fun client() = Spake2("adb pair client\u0000".toByteArray(), "adb pair server\u0000".toByteArray(),
        "123456-secret".toByteArray(), ByteArray(64) { (it * 7).toByte() })

    /** Réponse et clé produites par BoringSSL, la bibliothèque qu’Android utilise. */
    @Test fun spake2CommeBoringSsl() {
        val a = client()
        assertArrayEquals(hexa("9874e49fba5a7ae2223c145ab8271c183a5c9eccd6c469cc3c6f498f4c2378f0"), a.message)
        assertArrayEquals(
            hexa("8c936785fbe0de7c29da125d5087f82a4e57a89eb4ed99181579d43bf1813bfb3c914ae585f52bc917b6d08859fd1950f34b8b765f7550d26a4bc5de28718347"),
            a.cle(hexa("ceaa4f248e7d21cfc03c915620a0e600bbfad799cd6840c291b154543c0b312e")))
    }

    @Test fun spake2RefuseUnPointInvalide() {
        assertNull(client().cle(ByteArray(31)))
        assertNull(client().cle(ByteArray(32).also { it[0] = 2 }))
    }

    @Test fun cleRelueALIdentique() {
        val cle = CleAdb.creer()
        val relue = CleAdb.relire(cle.enregistrement)
        assertArrayEquals(cle.publiqueAdb, relue.publiqueAdb)
        relue.certificat.verify(cle.certificat.publicKey)
        assertTrue(String(cle.publiqueAdb).endsWith(" TennoDuo\u0000"))
    }

    @Test fun larretNeSeTrouvePasLuiMeme() {
        val motif = Regex(Commandes.ARRETER.substringAfter('\'').substringBefore('\''))
        assertFalse(motif.containsMatchIn(Commandes.ARRETER))
        assertTrue(motif.containsMatchIn(Commandes.NOM))
    }

    @Test fun demarrageLisible() {
        val c = Commandes.demarrer("/data/app/~~a==/base.apk", "fr.tennocore.duo", 10234, 21000, "abc")
        val o = options(c.replace("'", "").split(' ').toTypedArray())
        assertEquals("fr.tennocore.duo", o["paquet"])
        assertEquals("10234", o["uid"])
        assertTrue(c.contains(" io.github.xiaomibutton.remapper.autonome.Serveur "))
        assertTrue(runCatching { Commandes.demarrer("/x'; id", "p", 1, 1, "j") }.isFailure)
    }

    @Test fun pointsDEntreeStatiques() {
        for (c in listOf(Serveur::class.java, LanceurEnfant::class.java))
            assertTrue(java.lang.reflect.Modifier.isStatic(c.getMethod("main", Array<String>::class.java).modifiers))
    }
}
