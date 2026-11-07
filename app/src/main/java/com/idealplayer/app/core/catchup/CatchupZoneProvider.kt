package com.idealplayer.app.core.catchup

import com.idealplayer.app.core.database.ProviderAccountDao
import com.idealplayer.app.core.datastore.SettingsDataStore
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

/** Resolves the catch-up URL time zone from the user's setting and the provider's reported zone. */
@Singleton
class CatchupZoneProvider @Inject constructor(
    private val settings: SettingsDataStore,
    private val accounts: ProviderAccountDao
) {
    suspend fun zoneFor(playlistId: Long): ZoneId {
        val current = settings.settings.first()
        val mode = CatchupTimeMode.from(current.catchupTimeMode)
        val serverZone = if (mode == CatchupTimeMode.SERVER) accounts.get(playlistId)?.serverTimezone.orEmpty() else ""
        return catchupZone(mode, current.catchupOffsetMinutes, serverZone)
    }
}
