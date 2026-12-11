package com.idealplayer.app.core.connected

import java.io.ByteArrayOutputStream
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Pure JCA implementation of RFC 5869 HKDF using HmacSHA256.
 */
object HkdfSha256 {
    const val HASH_LENGTH = 32
    private const val MAX_OUTPUT_LENGTH = 255 * HASH_LENGTH
    private const val HMAC_ALGORITHM = "HmacSHA256"

    fun extract(salt: ByteArray, ikm: ByteArray): ByteArray {
        val effectiveSalt = if (salt.isEmpty()) ByteArray(HASH_LENGTH) else salt
        return hmacSha256(key = effectiveSalt, data = ikm)
    }

    fun expand(prk: ByteArray, info: ByteArray, length: Int): ByteArray {
        require(prk.size >= HASH_LENGTH) { "PRK must be at least $HASH_LENGTH bytes" }
        require(length in 1..MAX_OUTPUT_LENGTH) {
            "HKDF output length must be between 1 and $MAX_OUTPUT_LENGTH bytes"
        }

        val blocks = (length + HASH_LENGTH - 1) / HASH_LENGTH
        val output = ByteArrayOutputStream(blocks * HASH_LENGTH)
        var previousBlock = ByteArray(0)

        for (counter in 1..blocks) {
            val mac = Mac.getInstance(HMAC_ALGORITHM)
            mac.init(SecretKeySpec(prk, HMAC_ALGORITHM))
            if (previousBlock.isNotEmpty()) {
                mac.update(previousBlock)
            }
            if (info.isNotEmpty()) {
                mac.update(info)
            }
            mac.update(counter.toByte())
            previousBlock = mac.doFinal()
            output.write(previousBlock)
        }

        return output.toByteArray().copyOf(length)
    }

    fun deriveKey(
        ikm: ByteArray,
        salt: ByteArray,
        info: ByteArray,
        length: Int = HASH_LENGTH
    ): ByteArray {
        val prk = extract(salt = salt, ikm = ikm)
        return try {
            expand(prk = prk, info = info, length = length)
        } finally {
            prk.fill(0)
        }
    }

    private fun hmacSha256(key: ByteArray, data: ByteArray): ByteArray {
        val mac = Mac.getInstance(HMAC_ALGORITHM)
        mac.init(SecretKeySpec(key, HMAC_ALGORITHM))
        return mac.doFinal(data)
    }
}
