package me.ditom.downwind.engine

import java.math.BigInteger
import java.security.GeneralSecurityException
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/**
 * The small part of OpenPGP (RFC 4880) that yt-dlp releases use: one version 4 RSA key and a
 * detached binary-document signature over it. Anything else is rejected.
 */
internal class ReleaseSignature private constructor(private val key: PublicKey) {
    fun verify(data: ByteArray, signature: ByteArray): Boolean = try {
        val packet = Packet.first(signature)
        check(packet.tag == SIGNATURE && packet.end == signature.size)
        val body = Reader(packet.body)
        check(body.byte() == VERSION && body.byte() == BINARY_DOCUMENT && body.byte() == RSA)
        val algorithm = when (body.byte()) {
            8 -> "SHA256withRSA"
            10 -> "SHA512withRSA"
            else -> error("Unsupported signature digest")
        }
        val hashedLength = body.short()
        body.take(hashedLength)
        val signed = packet.body.copyOfRange(0, body.at)
        body.take(body.short()) // Unhashed subpackets are not covered and are ignored.
        body.take(2) // Quick-check bytes of the digest. The RSA check below covers them.
        val value = body.integer()
        check(body.done)
        val modulusBytes = ((key as java.security.interfaces.RSAPublicKey).modulus.bitLength() + 7) / 8
        check(value.size <= modulusBytes)
        Signature.getInstance(algorithm).run {
            initVerify(key)
            update(data)
            update(signed)
            update(byteArrayOf(VERSION.toByte(), -1))
            update(java.nio.ByteBuffer.allocate(4).putInt(signed.size).array())
            verify(ByteArray(modulusBytes - value.size) + value)
        }
    } catch (_: GeneralSecurityException) {
        false
    } catch (_: IllegalStateException) {
        false
    } catch (_: IndexOutOfBoundsException) {
        false
    }

    companion object {
        /** yt-dlp release signing key, as published in the upstream repository. */
        const val YT_DLP_FINGERPRINT = "ac0cbbe6848d6a873464af4e57cf65933b5a7581"
        private const val SIGNATURE = 2
        private const val PUBLIC_KEY = 6
        private const val VERSION = 4
        private const val RSA = 1
        private const val BINARY_DOCUMENT = 0

        /** Reads the primary key from an armored block and accepts it only with the pinned fingerprint. */
        fun fromArmoredKey(armored: String, fingerprint: String): ReleaseSignature? = try {
            val encoded = armored.lines().map(String::trim)
                .dropWhile { it != "-----BEGIN PGP PUBLIC KEY BLOCK-----" }.drop(1)
                .takeWhile { !it.startsWith("-----END") && !it.startsWith("=") }
                .filter { it.isNotEmpty() && ':' !in it }
            val packet = Packet.first(Base64.getDecoder().decode(encoded.joinToString("")))
            check(packet.tag == PUBLIC_KEY)
            val digest = MessageDigest.getInstance("SHA-1").run {
                update(byteArrayOf(0x99.toByte(), (packet.body.size shr 8).toByte(), packet.body.size.toByte()))
                digest(packet.body)
            }
            check(digest.toHexString() == fingerprint)
            val body = Reader(packet.body)
            check(body.byte() == VERSION)
            body.take(4)
            check(body.byte() == RSA)
            val modulus = BigInteger(1, body.integer())
            val exponent = BigInteger(1, body.integer())
            check(modulus.bitLength() >= 4096)
            ReleaseSignature(KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(modulus, exponent)))
        } catch (_: GeneralSecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        } catch (_: IllegalStateException) {
            null
        } catch (_: IndexOutOfBoundsException) {
            null
        }

        /** For tests that sign with their own key. */
        fun withKey(key: PublicKey) = ReleaseSignature(key)
    }

    private class Reader(private val bytes: ByteArray) {
        var at = 0
            private set
        val done get() = at == bytes.size
        fun byte() = bytes[at++].toInt() and 0xff
        fun short() = byte() shl 8 or byte()
        fun take(length: Int): ByteArray {
            if (length < 0 || length > bytes.size - at) throw IndexOutOfBoundsException()
            return bytes.copyOfRange(at, at + length).also { at += length }
        }

        /** A multiprecision integer: a bit count followed by the big-endian value. */
        fun integer() = take((short() + 7) / 8)
    }

    private class Packet(val tag: Int, val body: ByteArray, val end: Int) {
        companion object {
            fun first(bytes: ByteArray): Packet {
                val reader = Reader(bytes)
                val header = reader.byte()
                check(header and 0x80 != 0)
                val newFormat = header and 0x40 != 0
                val tag = if (newFormat) header and 0x3f else header shr 2 and 0x0f
                val length = if (newFormat) {
                    val first = reader.byte()
                    when {
                        first < 192 -> first
                        first < 224 -> (first - 192 shl 8) + reader.byte() + 192
                        else -> error("Unsupported packet length")
                    }
                } else when (header and 3) {
                    0 -> reader.byte()
                    1 -> reader.short()
                    else -> error("Unsupported packet length")
                }
                return Packet(tag, reader.take(length), reader.at)
            }
        }
    }
}
