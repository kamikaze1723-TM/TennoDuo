package io.github.xiaomibutton.remapper.autonome

import java.io.DataInputStream
import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.SSLSocket

/** Le code à six chiffres n’est pas le bon, ou il a expiré. */
internal class CodeRefuse : IOException("wrong pairing code")

/**
 * « Associer l’appareil avec un code », côté ordinateur, mais depuis le téléphone lui-même.
 * [exporter] tire de la session TLS les 64 octets qui lient le code à cette connexion.
 */
internal class AssociationAdb(private val cle: CleAdb, private val exporter: (SSLSocket, String, Int) -> ByteArray) {

    @Throws(IOException::class)
    fun associer(port: Int, code: String) {
        connecterTls(port, cle).use { tls ->
            val secret = code.toByteArray() + exporter(tls, ETIQUETTE, 64)
            val spake = Spake2(MON_NOM, SON_NOM, secret)
            val entree = DataInputStream(tls.inputStream)
            envoyer(tls, MESSAGE, spake.message)
            val cleCommune = spake.cle(lire(entree, MESSAGE)) ?: throw CodeRefuse()
            val aes = SecretKeySpec(hkdf(cleCommune), "AES")

            // Type 0 (clé RSA), puis la clé, complétée par des zéros.
            val moi = ByteArray(TAILLE_INFOS)
            cle.publiqueAdb.copyInto(moi, 1)
            envoyer(tls, INFOS, chiffrer(Cipher.ENCRYPT_MODE, aes, moi))
            // Avec un mauvais code, Android ferme la connexion au lieu de répondre.
            val reponse = try { lire(entree, INFOS) } catch (_: IOException) { throw CodeRefuse() }
            val infos = try { chiffrer(Cipher.DECRYPT_MODE, aes, reponse) } catch (_: GeneralSecurityException) { throw CodeRefuse() }
            if (infos.size != TAILLE_INFOS) throw IOException("unexpected peer info")
        }
    }

    private fun envoyer(tls: SSLSocket, type: Byte, contenu: ByteArray) {
        tls.outputStream.write(ByteBuffer.allocate(6 + contenu.size).put(VERSION).put(type).putInt(contenu.size).put(contenu).array())
        tls.outputStream.flush()
    }

    private fun lire(entree: DataInputStream, type: Byte): ByteArray {
        val version = entree.readByte()
        val recu = entree.readByte()
        val taille = entree.readInt()
        if (version != VERSION || recu != type || taille !in 1..2 * TAILLE_INFOS) throw IOException("unexpected pairing packet")
        return ByteArray(taille).also(entree::readFully)
    }

    // Une clé par association et un seul message dans chaque sens : le numéro de séquence reste à zéro, comme dans adb.
    private fun chiffrer(mode: Int, cle: SecretKeySpec, octets: ByteArray): ByteArray =
        Cipher.getInstance("AES/GCM/NoPadding").run {
            init(mode, cle, GCMParameterSpec(128, ByteArray(12)))
            doFinal(octets)
        }

    private fun hkdf(secret: ByteArray): ByteArray {
        fun hmac(cle: ByteArray, texte: ByteArray) =
            Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(cle, "HmacSHA256")); doFinal(texte) }
        return hmac(hmac(ByteArray(32), secret), "adb pairing_auth aes-128-gcm key".toByteArray() + 1).copyOf(16)
    }

    private companion object {
        const val VERSION: Byte = 1
        const val MESSAGE: Byte = 0
        const val INFOS: Byte = 1
        const val TAILLE_INFOS = 8192
        // Android compte le zéro final des chaînes C dans ces trois textes.
        const val ETIQUETTE = "adb-label\u0000"
        val MON_NOM = "adb pair client\u0000".toByteArray()
        val SON_NOM = "adb pair server\u0000".toByteArray()
    }
}

internal val LOCAL: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
internal const val ATTENTE_MS = 10_000

internal fun ouvrirSocket(port: Int) = Socket().apply {
    try {
        connect(InetSocketAddress(LOCAL, port), ATTENTE_MS)
        tcpNoDelay = true
        soTimeout = ATTENTE_MS
    } catch (e: IOException) {
        close()
        throw e
    }
}

internal fun connecterTls(port: Int, cle: CleAdb): SSLSocket = passerEnTls(ouvrirSocket(port), port, cle)

internal fun passerEnTls(brut: Socket, port: Int, cle: CleAdb): SSLSocket =
    try {
        (cle.tls.socketFactory.createSocket(brut, "127.0.0.1", port, true) as SSLSocket).apply {
            useClientMode = true
            startHandshake()
        }
    } catch (e: IOException) {
        brut.close()
        throw e
    }
