package io.github.xiaomibutton.remapper.autonome

import java.io.ByteArrayOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.IOException
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** La clé de TennoDuo n’est pas (ou plus) dans les appareils associés. */
internal class AssociationPerdue(cause: Throwable) : IOException("not paired", cause)

/** Le strict nécessaire du protocole adb : se connecter au téléphone lui-même et y lancer une commande. */
internal class ClientAdb(private val port: Int, private val cle: CleAdb) : Closeable {
    private var socket: Socket = ouvrirSocket(port)
    private var entree = DataInputStream(socket.getInputStream())
    private var dernier = 0

    init {
        try {
            ecrire(CNXN, VERSION, TAILLE_MAX, "host::\u0000".toByteArray())
            if (lire().commande != STLS) throw IOException("adb did not offer TLS")
            ecrire(STLS, VERSION, 0)
            // En TLS 1.3, un refus de la clé n’apparaît qu’à la première lecture.
            try {
                socket = passerEnTls(socket, port, cle)
                entree = DataInputStream(socket.getInputStream())
                if (lire().commande != CNXN) throw IOException("adb refused the connection")
            } catch (e: IOException) {
                throw AssociationPerdue(e)
            }
        } catch (e: Throwable) {
            close()
            throw e
        }
    }

    /** Lance [commande] dans le shell du téléphone et rend tout ce qu’elle affiche. */
    fun shell(commande: String): String {
        val ici = ++dernier
        ecrire(OPEN, ici, 0, "shell:$commande\u0000".toByteArray())
        val sortie = ByteArrayOutputStream()
        while (true) {
            val m = lire()
            if (m.arg1 != ici) continue
            when (m.commande) {
                OKAY -> Unit
                WRTE -> {
                    if (sortie.size() < SORTIE_MAX) sortie.write(m.contenu)
                    ecrire(OKAY, ici, m.arg0)
                }
                CLSE -> {
                    ecrire(CLSE, ici, m.arg0)
                    return sortie.toString("UTF-8").trim()
                }
                else -> throw IOException("unexpected adb message")
            }
        }
    }

    private class Message(val commande: Int, val arg0: Int, val arg1: Int, val contenu: ByteArray)

    private fun ecrire(commande: Int, arg0: Int, arg1: Int, contenu: ByteArray = ByteArray(0)) {
        val b = ByteBuffer.allocate(24 + contenu.size).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(commande).putInt(arg0).putInt(arg1).putInt(contenu.size)
            .putInt(contenu.sumOf { it.toInt() and 0xFF }).putInt(commande.inv()).put(contenu)
        socket.getOutputStream().run { write(b.array()); flush() }
    }

    private fun lire(): Message {
        val tete = ByteArray(24).also(entree::readFully)
        val b = ByteBuffer.wrap(tete).order(ByteOrder.LITTLE_ENDIAN)
        val commande = b.int
        val arg0 = b.int
        val arg1 = b.int
        val taille = b.int
        b.int
        if (b.int != commande.inv() || taille !in 0..CONTENU_MAX) throw IOException("bad adb message")
        return Message(commande, arg0, arg1, ByteArray(taille).also(entree::readFully))
    }

    override fun close() { runCatching { socket.close() } }

    private companion object {
        const val CNXN = 0x4e584e43
        const val OPEN = 0x4e45504f
        const val OKAY = 0x59414b4f
        const val CLSE = 0x45534c43
        const val WRTE = 0x45545257
        const val STLS = 0x534c5453
        const val VERSION = 0x01000000
        const val TAILLE_MAX = 4096
        const val CONTENU_MAX = 1 shl 20
        const val SORTIE_MAX = 64 * 1024
    }
}
