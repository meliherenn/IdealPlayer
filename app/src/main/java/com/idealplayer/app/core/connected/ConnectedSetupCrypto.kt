package com.idealplayer.app.core.connected

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECFieldFp
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Connected IdealPlayer v2 cryptographic primitives built strictly on standard JCA APIs:
 * - ECDH P-256 (secp256r1)
 * - Uncompressed X9.62 point wire format (65 bytes: 0x04 || X(32) || Y(32))
 * - HKDF-SHA256 (salt = UTF-8 pairing code, info = "idealplayer-connected-v2", 32-byte key)
 * - AES-256-GCM (12-byte IV, 128-bit tag, AAD = UTF-8 "idealplayer-connected-v2|" + pairingCode)
 * - GZIP payload compression with bounded decompression
 */
object ConnectedSetupCrypto {
    const val UNCOMPRESSED_POINT_BYTES = 65
    const val COORDINATE_BYTES = 32
    const val CLAIM_SECRET_BYTES = 32
    const val GCM_IV_BYTES = 12
    const val GCM_TAG_BITS = 128
    const val MIN_CIPHERTEXT_BYTES = 17 // >= 1 byte ciphertext + 16-byte GCM tag

    private const val CURVE_NAME = "secp256r1"
    private const val UNCOMPRESSED_POINT_PREFIX: Byte = 0x04
    private val BASE64URL_PATTERN = Regex("^[A-Za-z0-9_-]+$")
    private val PAIRING_CODE_PATTERN = Regex("^[A-HJ-NP-Z2-9]{8}$")

    private val p256Params: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply {
            init(ECGenParameterSpec(CURVE_NAME))
        }.getParameterSpec(ECParameterSpec::class.java)
    }

    fun base64UrlEncode(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    fun base64UrlDecodeStrict(encoded: String): ByteArray {
        require(encoded.isNotEmpty() && encoded.length % 4 != 1 && BASE64URL_PATTERN.matches(encoded)) {
            "Invalid base64url encoding"
        }
        val decoded = Base64.getUrlDecoder().decode(encoded)
        require(base64UrlEncode(decoded) == encoded) {
            "Non-canonical base64url encoding"
        }
        return decoded
    }

    fun sha256(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    fun encodeBase32PairingAlphabet(bytes: ByteArray): String {
        val output = StringBuilder((bytes.size * 8 + 4) / 5)
        var buffer = 0
        var bitsLeft = 0
        for (byte in bytes) {
            buffer = (buffer shl 8) or (byte.toInt() and 0xFF)
            bitsLeft += 8
            while (bitsLeft >= 5) {
                bitsLeft -= 5
                output.append(CONNECTED_PAIRING_ALPHABET[(buffer ushr bitsLeft) and 0x1F])
            }
        }
        if (bitsLeft > 0) {
            output.append(CONNECTED_PAIRING_ALPHABET[(buffer shl (5 - bitsLeft)) and 0x1F])
        }
        return output.toString()
    }

    fun computePublicKeyFingerprint(rawPublicKey: ByteArray): String {
        require(rawPublicKey.size == UNCOMPRESSED_POINT_BYTES && rawPublicKey[0] == UNCOMPRESSED_POINT_PREFIX) {
            "Public key must be a 65-byte uncompressed X9.62 P-256 point"
        }
        val digest = sha256(rawPublicKey)
        return encodeBase32PairingAlphabet(digest).take(CONNECTED_PAIRING_FINGERPRINT_LENGTH)
    }

    fun generateP256KeyPair(random: SecureRandom = SecureRandom()): KeyPair {
        val generator = KeyPairGenerator.getInstance("EC")
        generator.initialize(ECGenParameterSpec(CURVE_NAME), random)
        return generator.generateKeyPair()
    }

    fun generateClaimSecret(random: SecureRandom = SecureRandom()): ByteArray =
        ByteArray(CLAIM_SECRET_BYTES).also(random::nextBytes)

    fun hashClaimSecret(claimSecret: ByteArray): String {
        require(claimSecret.size == CLAIM_SECRET_BYTES) {
            "Claim secret must be $CLAIM_SECRET_BYTES bytes"
        }
        return base64UrlEncode(sha256(claimSecret))
    }

    fun encodeUncompressedPoint(publicKey: ECPublicKey): ByteArray {
        val point = publicKey.w
        require(point != ECPoint.POINT_INFINITY) { "Public key point cannot be infinity" }
        val x = bigIntegerToFixed32Bytes(point.affineX)
        val y = bigIntegerToFixed32Bytes(point.affineY)
        return ByteArray(UNCOMPRESSED_POINT_BYTES).apply {
            this[0] = UNCOMPRESSED_POINT_PREFIX
            System.arraycopy(x, 0, this, 1, COORDINATE_BYTES)
            System.arraycopy(y, 0, this, 1 + COORDINATE_BYTES, COORDINATE_BYTES)
        }
    }

    fun decodeUncompressedPoint(rawPoint: ByteArray): ECPublicKey {
        require(rawPoint.size == UNCOMPRESSED_POINT_BYTES && rawPoint[0] == UNCOMPRESSED_POINT_PREFIX) {
            "Expected 65-byte uncompressed X9.62 point"
        }
        val x = BigInteger(1, rawPoint.copyOfRange(1, 1 + COORDINATE_BYTES))
        val y = BigInteger(1, rawPoint.copyOfRange(1 + COORDINATE_BYTES, UNCOMPRESSED_POINT_BYTES))
        validatePointOnP256Curve(x, y)
        val spec = ECPublicKeySpec(ECPoint(x, y), p256Params)
        return KeyFactory.getInstance("EC").generatePublic(spec) as ECPublicKey
    }

    fun deriveEcdhSharedSecret(
        privateKey: ECPrivateKey,
        peerPublicKey: ECPublicKey
    ): ByteArray {
        val agreement = KeyAgreement.getInstance("ECDH")
        agreement.init(privateKey)
        agreement.doPhase(peerPublicKey, true)
        val secret = agreement.generateSecret()
        require(secret.size == COORDINATE_BYTES) {
            "Unexpected ECDH shared secret length: ${secret.size}"
        }
        return secret
    }

    fun deriveAesKey(sharedSecret: ByteArray, pairingCode: String): ByteArray {
        val normalizedCode = requireNormalizedCode(pairingCode)
        return HkdfSha256.deriveKey(
            ikm = sharedSecret,
            salt = normalizedCode.toByteArray(Charsets.UTF_8),
            info = CONNECTED_SETUP_HKDF_INFO.toByteArray(Charsets.UTF_8),
            length = 32
        )
    }

    fun encryptEnvelope(
        tvPublicKey: ECPublicKey,
        pairingCode: String,
        plainJsonBytes: ByteArray,
        random: SecureRandom = SecureRandom(),
        ephemeralKeyPair: KeyPair? = null,
        ivOverride: ByteArray? = null
    ): ConnectedPairingEnvelope {
        val normalizedCode = requireNormalizedCode(pairingCode)
        val ephemeral = ephemeralKeyPair ?: generateP256KeyPair(random)
        val iv = ivOverride?.copyOf() ?: ByteArray(GCM_IV_BYTES).also(random::nextBytes)
        require(iv.size == GCM_IV_BYTES) { "IV must be $GCM_IV_BYTES bytes" }

        val sharedSecret = deriveEcdhSharedSecret(ephemeral.private as ECPrivateKey, tvPublicKey)
        val aesKey = try {
            deriveAesKey(sharedSecret, normalizedCode)
        } finally {
            sharedSecret.fill(0)
        }

        val ciphertext = try {
            val compressed = gzipCompress(plainJsonBytes)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(aesKey, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD("$CONNECTED_SETUP_AAD_PREFIX$normalizedCode".toByteArray(Charsets.UTF_8))
            cipher.doFinal(compressed)
        } finally {
            aesKey.fill(0)
        }

        require(ciphertext.size <= CONNECTED_SETUP_MAX_CIPHERTEXT_BYTES) {
            "Compressed ciphertext exceeds 4 MB limit"
        }

        return ConnectedPairingEnvelope(
            ephemeralPublicKey = base64UrlEncode(encodeUncompressedPoint(ephemeral.public as ECPublicKey)),
            iv = base64UrlEncode(iv),
            ciphertext = base64UrlEncode(ciphertext)
        )
    }

    fun decryptEnvelope(
        tvPrivateKey: ECPrivateKey,
        pairingCode: String,
        envelope: ConnectedPairingEnvelope
    ): ByteArray {
        val normalizedCode = requireNormalizedCode(pairingCode)
        val peerPublicRaw = base64UrlDecodeStrict(envelope.ephemeralPublicKey)
        val peerPublicKey = decodeUncompressedPoint(peerPublicRaw)

        val iv = base64UrlDecodeStrict(envelope.iv)
        require(iv.size == GCM_IV_BYTES) { "IV must be $GCM_IV_BYTES bytes" }

        val ciphertext = base64UrlDecodeStrict(envelope.ciphertext)
        require(ciphertext.size in MIN_CIPHERTEXT_BYTES..CONNECTED_SETUP_MAX_CIPHERTEXT_BYTES) {
            "Ciphertext length out of allowed bounds"
        }

        val sharedSecret = deriveEcdhSharedSecret(tvPrivateKey, peerPublicKey)
        val aesKey = try {
            deriveAesKey(sharedSecret, normalizedCode)
        } finally {
            sharedSecret.fill(0)
        }

        val compressed = try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(aesKey, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, iv)
            )
            cipher.updateAAD("$CONNECTED_SETUP_AAD_PREFIX$normalizedCode".toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext)
        } finally {
            aesKey.fill(0)
        }

        return gzipDecompressBounded(compressed, CONNECTED_SETUP_MAX_DECOMPRESSED_BYTES)
    }

    fun gzipCompress(plainBytes: ByteArray): ByteArray {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { gzip ->
            gzip.write(plainBytes)
        }
        return output.toByteArray()
    }

    fun gzipDecompressBounded(
        compressedBytes: ByteArray,
        maxBytes: Int = CONNECTED_SETUP_MAX_DECOMPRESSED_BYTES
    ): ByteArray {
        require(compressedBytes.isNotEmpty()) { "Compressed payload is empty" }
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        GZIPInputStream(ByteArrayInputStream(compressedBytes)).use { gzip ->
            while (true) {
                val read = gzip.read(buffer)
                if (read < 0) break
                total += read
                require(total <= maxBytes) {
                    "Decompressed payload exceeds $maxBytes byte safety limit"
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    internal fun bigIntegerToFixed32Bytes(value: BigInteger): ByteArray {
        require(value.signum() >= 0) { "Coordinate must be non-negative" }
        val raw = value.toByteArray()
        val result = ByteArray(COORDINATE_BYTES)
        return when {
            raw.size == COORDINATE_BYTES -> {
                System.arraycopy(raw, 0, result, 0, COORDINATE_BYTES)
                result
            }
            raw.size == COORDINATE_BYTES + 1 && raw[0] == 0.toByte() -> {
                System.arraycopy(raw, 1, result, 0, COORDINATE_BYTES)
                result
            }
            raw.size < COORDINATE_BYTES -> {
                System.arraycopy(raw, 0, result, COORDINATE_BYTES - raw.size, raw.size)
                result
            }
            else -> throw IllegalArgumentException("Coordinate exceeds 32 bytes")
        }
    }

    private fun validatePointOnP256Curve(x: BigInteger, y: BigInteger) {
        val curve = p256Params.curve
        val prime = (curve.field as ECFieldFp).p
        require(x.signum() >= 0 && x < prime && y.signum() >= 0 && y < prime) {
            "Point coordinates out of field range"
        }
        val lhs = y.multiply(y).mod(prime)
        val rhs = x.multiply(x).mod(prime)
            .multiply(x).mod(prime)
            .add(curve.a.multiply(x))
            .add(curve.b)
            .mod(prime)
        require(lhs == rhs) { "Point does not lie on P-256 curve" }
    }

    private fun requireNormalizedCode(code: String): String {
        val normalized = code.trim().uppercase(Locale.ROOT)
        require(PAIRING_CODE_PATTERN.matches(normalized)) {
            "Connected IdealPlayer pairing code must be $CONNECTED_PAIRING_CODE_LENGTH characters"
        }
        return normalized
    }
}
