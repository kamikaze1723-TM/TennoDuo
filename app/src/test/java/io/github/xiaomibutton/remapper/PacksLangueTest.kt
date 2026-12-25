package io.github.xiaomibutton.remapper

import java.io.File
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class PacksLangueTest {
    private val reference = ReferenceEcrans.livree
    private val connus = Langue.table("en").keys

    @After
    fun vider() {
        Langue.installer(emptyList())
        Langue.choisie = null
    }

    private fun lire(code: String = "it", nom: String = "Italiano", ajout: JSONObject.() -> Unit) =
        PacksLangue.analyser(
            JSONObject().put("format", "tenno-langue").put("code", code).put("nom", nom).apply(ajout).toString(), connus, reference)

    private fun refuse(texte: String) = assertThrows(Exception::class.java) { PacksLangue.analyser(texte, connus, reference) }

    @Test
    fun uneLangueAjouteeTraduitEtLeResteEstEnAnglais() {
        val r = lire { put("textes", JSONObject().put("Rechercher", "Cerca").put("Étape {0} : {1}", "Passo {0}: {1}").put("Retour", "")) }
        assertEquals(0, r.ignores)
        Langue.installer(listOf(r.pack))
        Langue.avec("it") {
            assertEquals("Cerca", tr("Rechercher"))
            assertEquals("Passo 1: x", tr("Étape {0} : {1}", 1, "x"))
            assertEquals("Back", tr("Retour"))
        }
        assertTrue("it" in Langue.codes)
    }

    @Test
    fun corrigeUneLangueLivreeEtRafraichitLesListes() {
        assertEquals("Doble pulsación", Langue.avec("es") { GestureSlot.DOUBLE.title })
        val avant = Langue.avec("es") { ActionLibrary.find("media.next")!!.title }
        Langue.installer(listOf(lire("es", "Español") { put("textes", JSONObject().put("Piste suivante", "Siguiente tema")) }.pack))
        assertEquals("Pista siguiente", avant)
        assertEquals("Siguiente tema", Langue.avec("es") { ActionLibrary.find("media.next")!!.title })
        assertEquals("Doble pulsación", Langue.avec("es") { GestureSlot.DOUBLE.title })
    }

    @Test
    fun ecarteLesTextesQuiFeraientPlanter() {
        val r =
            lire {
                put("textes", JSONObject().put("Rechercher", "Cerca").put("Étape {0} : {1}", "Passo {0}").put("inconnu", "x"))
                put(
                    "ecrans",
                    JSONObject()
                        .put("rear_gallery_named", "x")
                        .put("rear_about_version", "x")
                        .put(reference.ecrans.entries.first { it.value.contains("%1\$s") }.key, "%1\$d")
                        .put(reference.ecrans.entries.first { it.value == "Copy" }.key, "Copia"))
                put(
                    "pluriels",
                    JSONObject()
                        .put("rear_images_added", JSONObject().put("one", "%d immagine").put("other", "%d immagini"))
                        .put("rear_every_hours", JSONObject().put("one", "%d ora")))
            }
        assertEquals(1, r.pack.textes.size)
        assertEquals(listOf("Copia"), r.pack.ecrans.values.toList())
        assertEquals(setOf("rear_images_added"), r.pack.pluriels.keys)
        assertEquals(6, r.ignores)
    }

    @Test
    fun refuseLesMauvaisFichiers() {
        refuse("bonjour")
        refuse("{}")
        refuse("""{"format":"tenno-ecran-arriere-theme","code":"it","nom":"x"}""")
        val textes = JSONObject().put("Rechercher", "x")
        for (code in listOf("xx", "", "../it", "IT", "it_IT", "italien"))
            assertThrows(code, Exception::class.java) { lire(code) { put("textes", textes) } }
        assertThrows(Exception::class.java) { lire(nom = " ") { put("textes", textes) } }
        assertThrows(Exception::class.java) { lire { } }
    }

    @Test
    fun ditLHeureAvecLesMotsDuFichier() {
        val r =
            lire {
                put("textes", JSONObject().put("Rechercher", "Cerca"))
                put("heures", org.json.JSONArray(List(24) { "h$it" }))
                put("minutes", org.json.JSONArray(List(60) { "m$it" }))
                put("heure", "{h} e {m}")
            }
        assertEquals("h9 e m5", r.pack.heureEnLettres(9, 5))
        assertEquals("h9", r.pack.heureEnLettres(9, 0))
        assertNull(lire { put("textes", JSONObject().put("Rechercher", "Cerca")) }.pack.heureEnLettres(9, 5))
        // Ce qui est enregistré se relit à l’identique.
        val relu = PacksLangue.analyser(r.pack.json().toString(), connus, reference).pack
        assertEquals(r.pack.json().toString(), relu.json().toString())
    }

    @Test
    fun laReferenceSuitLesTextesDesEcrans() {
        val dossier = File((System.getProperty("sources") ?: "src/main/java") + "/../res/values")
        val noms = Regex("""<string name="([^"]+)"""")
        val attendus =
            listOf("accessibility", "lock_admin", "media", "rear_strings", "rear_workspace", "pin_label")
                .flatMap { f -> noms.findAll(File(dossier, "$f.xml").readText()).map { it.groupValues[1] } }
                .toSet()
        assertEquals(attendus, reference.ecrans.keys)
    }

    @Test
    fun fabriqueUneTableAndroid() {
        val table =
            TableRessources.fabriquer(
                "io.github.xiaomibutton.remapper",
                mapOf(0x7f1002bc to "Appunta dietro", 0x7f100005 to "Più\nlinee 🐍"),
                mapOf(0x7f0f0001 to mapOf("one" to "+%d altro", "few" to "+%d", "other" to "+%d altri")),
                listOf("", "fr", "es", "de"))
        assertEquals(table.size, (4..7).sumOf { (table[it].toInt() and 0xff) shl (8 * (it - 4)) })
        System.getProperty("table")?.let { File(it).writeBytes(table) }
    }
}

class ModeleLangueTest {
    /** Le modèle distribué, une fois son code et son nom remplis, doit être accepté en entier. */
    @Test
    fun leModeleCompleteEstAccepte() {
        val f = File(System.getProperty("modele") ?: return)
        val o = JSONObject(f.readText()).put("code", "it").put("nom", "Italiano")
        val r = PacksLangue.analyser(o.toString(2), Langue.table("en").keys, ReferenceEcrans.livree)
        assertEquals(0, r.ignores)
        assertEquals(Langue.table("en").size + ReferenceEcrans.livree.run { ecrans.size + pluriels.size }, r.pack.taille)
    }
}
