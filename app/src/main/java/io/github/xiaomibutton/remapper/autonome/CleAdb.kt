package io.github.xiaomibutton.remapper.autonome

import java.io.ByteArrayInputStream
import java.math.BigInteger
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.interfaces.RSAPrivateCrtKey
import java.security.interfaces.RSAPublicKey
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.RSAPublicKeySpec
import java.util.Base64
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager

/** L’identité de TennoDuo auprès du débogage sans fil : une clé RSA qui ne quitte pas le téléphone. */
internal class CleAdb(private val privee: RSAPrivateCrtKey) {
    private val publique =
        KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(privee.modulus, privee.publicExponent)) as RSAPublicKey

    /** À garder dans les données privées de l’app. */
    val enregistrement: ByteArray get() = privee.encoded

    /** La clé publique au format d’Android (celui de adbkey.pub), suivie du nom affiché dans les appareils associés. */
    val publiqueAdb: ByteArray by lazy {
        val mots = TAILLE / 4
        val r32 = BigInteger.ONE.shiftLeft(32)
        val n = publique.modulus
        val b = ByteBuffer.allocate(8 + 2 * TAILLE + 4).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(mots)
        b.putInt(n.mod(r32).modInverse(r32).negate().toInt())
        for (valeur in listOf(n, BigInteger.ONE.shiftLeft(TAILLE * 8).modPow(BigInteger.TWO, n)))
            for (i in 0 until mots) b.putInt(valeur.shiftRight(32 * i).toInt())
        b.putInt(publique.publicExponent.toInt())
        Base64.getEncoder().encode(b.array()) + " $NOM\u0000".toByteArray()
    }

    val certificat: X509Certificate by lazy {
        val algo = der(0x30, der(0x06, 0x2A, 0x86, 0x48, 0x86, 0xF7, 0x0D, 0x01, 0x01, 0x0B), der(0x05, ByteArray(0)))
        val nom = der(0x30, der(0x31, der(0x30, der(0x06, 0x55, 0x04, 0x03), der(0x0C, NOM.toByteArray()))))
        val dates = der(0x30, der(0x17, "700101000000Z".toByteArray()), der(0x17, "491231235959Z".toByteArray()))
        val corps =
            der(0x30, der(0xA0, der(0x02, 0x02)), der(0x02, 0x01), algo, nom, dates, nom, publique.encoded)
        val signature = Signature.getInstance("SHA256withRSA").run {
            initSign(privee)
            update(corps)
            sign()
        }
        val complet = der(0x30, corps, algo, der(0x03, byteArrayOf(0) + signature))
        CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(complet)) as X509Certificate
    }

    /**
     * Android présente un certificat fabriqué sur place : il n’y a rien à vérifier par une autorité. L’app ne se
     * connecte qu’à 127.0.0.1, et c’est le code à six chiffres qui prouve que l’autre côté est bien le téléphone.
     */
    val tls: SSLContext by lazy {
        SSLContext.getInstance("TLSv1.3").apply { init(arrayOf(Identite()), arrayOf(ConfianceLocale), SecureRandom()) }
    }

    private inner class Identite : X509ExtendedKeyManager() {
        override fun chooseClientAlias(types: Array<out String>?, emetteurs: Array<out Principal>?, s: Socket?) =
            NOM.takeIf { types == null || types.any { it.startsWith("RSA") } }
        override fun chooseEngineClientAlias(types: Array<out String>?, emetteurs: Array<out Principal>?, e: SSLEngine?) =
            chooseClientAlias(types, emetteurs, null)
        override fun getCertificateChain(alias: String?): Array<X509Certificate> = arrayOf(certificat)
        override fun getPrivateKey(alias: String?): PrivateKey = privee
        override fun getClientAliases(type: String?, emetteurs: Array<out Principal>?): Array<String> = arrayOf(NOM)
        override fun getServerAliases(type: String?, emetteurs: Array<out Principal>?): Array<String>? = null
        override fun chooseServerAlias(type: String?, emetteurs: Array<out Principal>?, s: Socket?): String? = null
    }

    private object ConfianceLocale : X509ExtendedTrustManager() {
        override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?, s: Socket?) = refuser()
        override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?, e: SSLEngine?) = refuser()
        override fun checkClientTrusted(c: Array<out X509Certificate>?, a: String?) = refuser()
        override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?, s: Socket?) = verifier(s)
        override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?, e: SSLEngine?) = Unit
        override fun checkServerTrusted(c: Array<out X509Certificate>?, a: String?) = Unit
        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()

        private fun refuser(): Unit = throw java.security.cert.CertificateException("client only")
        private fun verifier(s: Socket?) {
            if (s?.inetAddress?.isLoopbackAddress == false) throw java.security.cert.CertificateException("loopback only")
        }
    }

    companion object {
        private const val NOM = "TennoDuo"
        private const val TAILLE = 256

        fun creer(): CleAdb {
            val g = KeyPairGenerator.getInstance("RSA").apply { initialize(TAILLE * 8) }
            return CleAdb(g.generateKeyPair().private as RSAPrivateCrtKey)
        }

        fun relire(octets: ByteArray): CleAdb =
            CleAdb(KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(octets)) as RSAPrivateCrtKey)

        private fun der(type: Int, vararg octets: Int) = der(type, octets.map { it.toByte() }.toByteArray())

        private fun der(type: Int, vararg blocs: ByteArray): ByteArray {
            val taille = blocs.sumOf { it.size }
            val entete = when {
                taille < 0x80 -> byteArrayOf(type.toByte(), taille.toByte())
                taille < 0x100 -> byteArrayOf(type.toByte(), 0x81.toByte(), taille.toByte())
                else -> byteArrayOf(type.toByte(), 0x82.toByte(), (taille shr 8).toByte(), taille.toByte())
            }
            return blocs.fold(entete) { a, b -> a + b }
        }
    }
}
