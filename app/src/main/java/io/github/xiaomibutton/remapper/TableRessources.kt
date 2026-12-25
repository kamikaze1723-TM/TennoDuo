package io.github.xiaomibutton.remapper

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Fabrique une petite table de ressources Android (`resources.arsc`) qui remplace des textes de
 * l’app. Les écrans XML lisent leurs textes dans ces tables : c’est le seul moyen de les traduire
 * avec une langue ajoutée après l’installation.
 */
internal object TableRessources {
    private const val PAQUET = 0x7f
    private const val RIEN = -1
    private val QUANTITES =
        mapOf(
            "other" to 0x01000004, "zero" to 0x01000005, "one" to 0x01000006, "two" to 0x01000007,
            "few" to 0x01000008, "many" to 0x01000009)

    private class Sortie {
        val flux = ByteArrayOutputStream()

        fun u8(v: Int) = apply { flux.write(v) }

        fun u16(v: Int) = u8(v and 0xff).u8(v shr 8 and 0xff)

        fun i32(v: Int) = u16(v and 0xffff).u16(v ushr 16)

        fun octets(o: ByteArray) = apply { flux.write(o) }

        fun aligner() = apply { while (flux.size() % 4 != 0) flux.write(0) }

        fun fin(): ByteArray = flux.toByteArray()
    }

    /** Un bloc : type, taille de l’en-tête, taille totale, puis le reste. */
    private fun bloc(type: Int, enTete: ByteArray, corps: ByteArray): ByteArray =
        Sortie().u16(type).u16(8 + enTete.size).i32(8 + enTete.size + corps.size).octets(enTete).octets(corps).fin()

    private fun textes(liste: List<String>): ByteArray {
        val donnees = Sortie()
        val positions = Sortie()
        for (t in liste) {
            positions.i32(donnees.flux.size())
            if (t.length > 0x7fff) donnees.u16(t.length ushr 16 or 0x8000)
            donnees.u16(t.length and 0xffff)
            t.forEach { donnees.u16(it.code) }
            donnees.u16(0)
        }
        donnees.aligner()
        val enTete = Sortie().i32(liste.size).i32(0).i32(0).i32(28 + 4 * liste.size).i32(0).fin()
        return bloc(0x0001, enTete, positions.octets(donnees.fin()).fin())
    }

    /** 64 octets de configuration ; seule la langue compte ici, vide pour la version par défaut. */
    private fun configuration(langue: String): ByteArray =
        ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN).putInt(0, 64).array().also { o ->
            langue.forEachIndexed { i, c -> o[8 + i] = c.code.toByte() }
        }

    /**
     * [simples] et [pluriels] vont de l’identifiant de la ressource à son texte. Chaque texte est
     * donné pour toutes les [langues] déjà présentes dans l’app, afin de l’emporter à chaque fois.
     */
    fun fabriquer(
        paquet: String,
        simples: Map<Int, String>,
        pluriels: Map<Int, Map<String, String>>,
        langues: List<String>,
    ): ByteArray {
        val valeurs = LinkedHashMap<String, Int>()
        fun valeur(t: String) = valeurs.getOrPut(t) { valeurs.size }
        fun type(id: Int) = id ushr 16 and 0xff
        fun rang(id: Int) = id and 0xffff
        val parType = (simples.keys + pluriels.keys).groupBy(::type).toSortedMap()
        val blocs = Sortie()
        for ((type, ids) in parType) {
            val nombre = ids.maxOf(::rang) + 1
            val presents = ids.associateBy(::rang)
            val drapeaux = Sortie()
            repeat(nombre) { drapeaux.i32(if (it in presents) 0x0004 else 0) }
            blocs.octets(bloc(0x0202, Sortie().u8(type).u8(0).u16(0).i32(nombre).fin(), drapeaux.fin()))
            for (langue in langues) {
                val positions = Sortie()
                val entrees = Sortie()
                repeat(nombre) { r ->
                    val id = presents[r]
                    if (id == null) positions.i32(RIEN)
                    else {
                        positions.i32(entrees.flux.size())
                        val simple = simples[id]
                        if (simple != null) entrees.u16(8).u16(0).i32(0).u16(8).u8(0).u8(0x03).i32(valeur(simple))
                        else {
                            // Android cherche dans ces listes par ordre croissant de clé.
                            val formes = pluriels.getValue(id).mapKeys { QUANTITES.getValue(it.key) }.toSortedMap()
                            entrees.u16(16).u16(1).i32(0).i32(0).i32(formes.size)
                            for ((cle, t) in formes) entrees.i32(cle).u16(8).u8(0).u8(0x03).i32(valeur(t))
                        }
                    }
                }
                val enTete =
                    Sortie().u8(type).u8(0).u16(0).i32(nombre).i32(84 + 4 * nombre).octets(configuration(langue)).fin()
                blocs.octets(bloc(0x0201, enTete, positions.octets(entrees.fin()).fin()))
            }
        }
        val types = textes(List(parType.keys.maxOrNull() ?: 0) { "type${it + 1}" })
        val cles = textes(listOf("texte"))
        val nom = Sortie()
        paquet.take(127).padEnd(128, '\u0000').forEach { nom.u16(it.code) }
        val enTete =
            Sortie().i32(PAQUET).octets(nom.fin()).i32(288).i32(parType.size).i32(288 + types.size).i32(1).i32(0).fin()
        val contenu = bloc(0x0200, enTete, Sortie().octets(types).octets(cles).octets(blocs.fin()).fin())
        return bloc(0x0002, Sortie().i32(1).fin(), textes(valeurs.keys.toList()) + contenu)
    }
}
