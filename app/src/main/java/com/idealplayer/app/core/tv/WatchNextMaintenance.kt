package com.idealplayer.app.core.tv

import com.idealplayer.app.core.datastore.SettingsDataStore
import com.idealplayer.app.core.model.ContentType
import com.idealplayer.app.core.security.ParentalControlManager
import com.idealplayer.app.data.repository.ContentRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the TV home screen consistent with app state: removes every card when the feature or
 * continue-watching is turned off or a parental lock is active, and drops cards whose content no
 * longer exists (deleted playlist, changed catalog) whenever the app starts.
 */
@Singleton
class WatchNextMaintenance @Inject constructor(
    private val publisher: WatchNextPublisher,
    private val settings: SettingsDataStore,
    private val parental: ParentalControlManager,
    private val content: ContentRepository
) {
    fun start(scope: CoroutineScope) {
        scope.launch {
            combine(
                settings.settings.map { it.watchNextEnabled && it.continueWatching },
                parental.state.map { !it.ready || it.enabled }
            ) { enabled, restricted -> enabled && !restricted }
                .distinctUntilChanged()
                .collect { allowed ->
                    if (!allowed) {
                        publisher.removeAll()
                    } else {
                        publisher.retainOnly { type, id ->
                            when (type) {
                                ContentType.MOVIE -> content.getMovie(id) != null
                                ContentType.SERIES -> content.getSeriesById(id) != null
                                ContentType.LIVE -> false
                            }
                        }
                    }
                }
        }
    }
}
