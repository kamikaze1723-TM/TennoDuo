package io.github.xiaomibutton.remapper.autonome

import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Le côté « client » de SPAKE2 sur Ed25519, tel que BoringSSL l’implémente et que le débogage sans fil d’Android
 * l’utilise pour vérifier le code à six chiffres. Sert une fois par association, sur le téléphone lui-même :
 * la clarté passe avant la vitesse.
 */
internal class Spake2(
    private val monNom: ByteArray,
    private val sonNom: ByteArray,
    motDePasse: ByteArray,
    alea: ByteArray = ByteArray(64).also { SecureRandom().nextBytes(it) },
) {
    private val empreinte = sha512(motDePasse)
    // Un multiple du cofacteur : un point piégé d’ordre faible ne donne rien.
    private val prive = petitBoutiste(alea).mod(ORDRE).shiftLeft(3)
    private val masque = petitBoutiste(empreinte).mod(ORDRE).let { w ->
        // Même correction que BoringSSL : w devient un multiple de 8 sans changer modulo l’ordre.
        generateSequence(w) { it + ORDRE }.first { !it.testBit(0) && !it.testBit(1) && !it.testBit(2) }
    }

    /** À envoyer à l’autre côté. */
    val message: ByteArray = (BASE * prive + M * masque).encoder()

    /** La clé commune, ou null si la réponse n’est pas un point de la courbe. */
    fun cle(sonMessage: ByteArray): ByteArray? {
        val recu = Point.decoder(sonMessage) ?: return null
        val partage = ((recu + (N * masque).oppose()) * prive).encoder()
        val suite = ByteArrayOutputStream()
        for (bloc in listOf(monNom, sonNom, message, sonMessage, partage, empreinte)) {
            for (i in 0 until 8) suite.write((bloc.size.toLong() ushr (8 * i)).toInt() and 0xFF)
            suite.write(bloc)
        }
        return sha512(suite.toByteArray())
    }

    /** Un point d’Ed25519 en coordonnées étendues (X:Y:Z:T). */
    internal class Point(private val x: BigInteger, private val y: BigInteger, private val z: BigInteger, private val t: BigInteger) {
        operator fun plus(o: Point): Point {
            val a = ((y - x) * (o.y - o.x)).mod(P)
            val b = ((y + x) * (o.y + o.x)).mod(P)
            val c = (t * DEUX_D * o.t).mod(P)
            val d = (z * o.z).shiftLeft(1).mod(P)
            val e = b - a
            val f = d - c
            val g = d + c
            val h = b + a
            return Point((e * f).mod(P), (g * h).mod(P), (f * g).mod(P), (e * h).mod(P))
        }

        operator fun times(k: BigInteger): Point {
            var r = Point(BigInteger.ZERO, BigInteger.ONE, BigInteger.ONE, BigInteger.ZERO)
            for (i in k.bitLength() - 1 downTo 0) {
                r += r
                if (k.testBit(i)) r += this
            }
            return r
        }

        fun oppose() = Point((P - x).mod(P), y, z, (P - t).mod(P))

        fun encoder(): ByteArray {
            val inv = z.modInverse(P)
            val xa = (x * inv).mod(P)
            val gros = (y * inv).mod(P).toByteArray()
            val r = ByteArray(32)
            for (i in gros.indices) if (gros.size - 1 - i < 32) r[gros.size - 1 - i] = gros[i]
            if (xa.testBit(0)) r[31] = (r[31].toInt() or 0x80).toByte()
            return r
        }

        companion object {
            fun decoder(octets: ByteArray): Point? {
                if (octets.size != 32) return null
                val impair = octets[31].toInt() and 0x80 != 0
                val y = petitBoutiste(octets.copyOf().also { it[31] = (it[31].toInt() and 0x7F).toByte() }).mod(P)
                val y2 = (y * y).mod(P)
                val x2 = ((y2 - BigInteger.ONE) * (D * y2 + BigInteger.ONE).modInverse(P)).mod(P)
                var x = x2.modPow((P + BigInteger.valueOf(3)).shiftRight(3), P)
                if ((x * x - x2).mod(P).signum() != 0) x = (x * RACINE).mod(P)
                if ((x * x - x2).mod(P).signum() != 0) return null
                if (x.testBit(0) != impair) x = (P - x).mod(P)
                return Point(x, y, BigInteger.ONE, (x * y).mod(P))
            }
        }
    }

    companion object {
        private val P = BigInteger.ONE.shiftLeft(255) - BigInteger.valueOf(19)
        private val ORDRE = BigInteger.ONE.shiftLeft(252) + BigInteger("27742317777372353535851937790883648493")
        private val D = (BigInteger.valueOf(-121665) * BigInteger.valueOf(121666).modInverse(P)).mod(P)
        private val DEUX_D = D.shiftLeft(1).mod(P)
        private val RACINE = BigInteger.TWO.modPow((P - BigInteger.ONE).shiftRight(2), P)
        private val BASE = point("5866666666666666666666666666666666666666666666666666666666666666")
        private val M = point("5ada7e4bf6ddd9adb6626d32131c6b5c51a1e347a3478f53cfcf441b88eed12e")
        private val N = point("10e3df0ae37d8e7a99b5fe74b44672103dbddcbd06af680d71329a11693bc778")

        private fun point(hexa: String) =
            checkNotNull(Point.decoder(hexa.chunked(2).map { it.toInt(16).toByte() }.toByteArray()))

        private fun petitBoutiste(octets: ByteArray) = BigInteger(1, octets.reversedArray())

        private fun sha512(octets: ByteArray) = MessageDigest.getInstance("SHA-512").digest(octets)
    }
}
