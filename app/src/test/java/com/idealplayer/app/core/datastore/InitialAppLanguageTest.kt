package com.idealplayer.app.core.datastore

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = android.app.Application::class, sdk = [33])
class InitialAppLanguageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val settings = SettingsDataStore(context, mockk(relaxed = true))

    // One test: the preferences file is a process-wide singleton.
    @Test fun `new installs follow the device and existing ones keep what they had`() = runBlocking<Unit> {
        context.dataStore.edit { it.clear() }
        settings.initializeAppLanguage()
        assertThat(settings.settings.first().appLanguage).isEqualTo("system")

        context.dataStore.edit { it.clear() }
        settings.updateLastPlaylistId(4L)
        settings.initializeAppLanguage()
        assertThat(settings.settings.first().appLanguage).isEqualTo("tr")

        settings.updateAppLanguage("en")
        settings.initializeAppLanguage()
        assertThat(settings.settings.first().appLanguage).isEqualTo("en")
    }
}
