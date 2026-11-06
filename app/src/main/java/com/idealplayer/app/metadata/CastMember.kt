package com.idealplayer.app.metadata

import com.idealplayer.app.core.common.Constants
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A credited actor shown in the detail screen's cast strip. */
@Serializable
data class CastMember(
    val name: String,
    val character: String = "",
    val profileUrl: String = ""
)

/** Profile photos are shown as small circles; w185 is TMDB's smallest sharp-enough size. */
internal const val TMDB_PROFILE_SIZE = "w185"
internal const val MAX_CAST_MEMBERS = 15

internal fun tmdbProfileUrl(profilePath: String?): String =
    profilePath?.takeIf { it.isNotBlank() }
        ?.let { "${Constants.TMDB_IMAGE_BASE_URL}$TMDB_PROFILE_SIZE$it" }
        .orEmpty()

private val castJson = Json { ignoreUnknownKeys = true }
private val castListSerializer = ListSerializer(CastMember.serializer())

/** Stored in `metadata_cache.castProfiles`; blank means "not fetched with photos yet". */
internal fun encodeCastMembers(members: List<CastMember>): String =
    if (members.isEmpty()) "" else castJson.encodeToString(castListSerializer, members)

internal fun decodeCastMembers(encoded: String): List<CastMember> =
    if (encoded.isBlank()) emptyList()
    else runCatching { castJson.decodeFromString(castListSerializer, encoded) }.getOrDefault(emptyList())
