package com.idealplayer.app.core.connected

import com.idealplayer.app.core.model.PlaylistType
import kotlinx.serialization.Serializable

const val CONNECTED_IDEALPLAYER_PAYLOAD_SOURCE = "connected-idealplayer"
const val CONNECTED_IDEALPLAYER_PAYLOAD_VERSION = 2
const val CONNECTED_PAIRING_CODE_LENGTH = 8
const val CONNECTED_PAIRING_FINGERPRINT_LENGTH = 6
const val CONNECTED_PAIRING_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
const val CONNECTED_SETUP_MAX_PLAYLIST_BYTES = 5L * 1024L * 1024L
const val CONNECTED_SETUP_MAX_CIPHERTEXT_BYTES = 4 * 1024 * 1024
const val CONNECTED_SETUP_MAX_DECOMPRESSED_BYTES = 8 * 1024 * 1024
const val CONNECTED_SETUP_HKDF_INFO = "idealplayer-connected-v2"
const val CONNECTED_SETUP_AAD_PREFIX = "idealplayer-connected-v2|"

@Serializable
data class ConnectedPairingOpenRequest(
    val code: String,
    val publicKey: String,
    val claimHash: String
)

@Serializable
data class ConnectedPairingEnvelope(
    val ephemeralPublicKey: String,
    val iv: String,
    val ciphertext: String
)

@Serializable
data class ConnectedPairingPollResponse(
    val status: String,
    val envelope: ConnectedPairingEnvelope? = null
)

@Serializable
data class ConnectedSetupPayload(
    val version: Int,
    val source: String,
    val pairingCode: String,
    val playlist: ConnectedPlaylistInfo
)

@Serializable
data class ConnectedPlaylistInfo(
    val name: String,
    val type: String,
    val epgUrl: String = "",
    val rememberOnStart: Boolean = true,
    val epgAutoSync: Boolean = true,
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val url: String = "",
    val fileName: String = "",
    val fileSize: Long = 0,
    val fileContent: String = ""
)

/**
 * Non-sensitive preview displayed in the TV confirmation dialog before persisting a remote setup
 * payload. Contains only the playlist name, type, and optional host — never the full URL,
 * username, password, or file contents.
 */
data class ConnectedPlaylistConfirmation(
    val name: String,
    val type: PlaylistType,
    val sourceHost: String?
)
