package com.idealplayer.app.core.security

import android.content.Context
import android.content.SharedPreferences
import androidx.test.core.app.ApplicationProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ParentalStorageTest {
    private fun store(): SharedPreferences = ApplicationProvider.getApplicationContext<Context>()
        .getSharedPreferences("parental-v2-${System.nanoTime()}", Context.MODE_PRIVATE)

    private class FakeLegacy(
        var present: Boolean,
        var values: Map<String, Any?>?,
        var userEntries: Int = values?.size ?: 0
    ) : LegacyParentalSource {
        var deleted = false
        override fun exists() = present && !deleted
        override fun read() = values
        override fun userEntryCount() = userEntries
        override fun delete() { deleted = true }
    }

    /** Marks encoded hashes so the test can prove the stored value went through the codec. */
    private class TaggingCodec(var readable: Boolean = true) : PinHashCodec {
        override fun encode(hash: String) = "enc:$hash"
        override fun decode(stored: String) = if (readable && stored.startsWith("enc:")) stored.removePrefix("enc:") else null
    }

    private fun manager(prefs: SharedPreferences, codec: PinHashCodec) =
        ParentalControlManager(preferences = { prefs }, hashCodec = codec)

    @Test fun `fresh install without legacy file is unlocked and does not ask for recovery`() = runBlocking<Unit> {
        val legacy = FakeLegacy(present = false, values = null)
        val prefs = ParentalStorage.open(store(), legacy, TaggingCodec())
        val state = manager(prefs, TaggingCodec()).snapshot()
        assertThat(state.ready).isTrue()
        assertThat(state.isPinSet).isFalse()
        assertThat(state.recoveryRequired).isFalse()
        assertThat(state.allows("Any category")).isTrue()
        assertThat(prefs.getBoolean(ParentalStorage.KEY_MIGRATED, false)).isTrue()
    }

    @Test fun `readable legacy settings are migrated with a wrapped hash and the legacy file is removed`() = runBlocking<Unit> {
        val codec = TaggingCodec()
        val legacyHash = PinHasher.hash("1234")
        val legacy = FakeLegacy(
            present = true,
            values = mapOf(
                "pin_set" to true,
                "pin_hash" to legacyHash,
                "child_lock_enabled" to true,
                "whitelist_kids" to true,
                "failed_attempts" to 2
            )
        )
        val prefs = ParentalStorage.open(store(), legacy, codec)
        assertThat(prefs.getString("pin_hash", null)).isEqualTo("enc:$legacyHash")
        assertThat(legacy.deleted).isTrue()

        val manager = manager(prefs, codec)
        val state = manager.snapshot()
        assertThat(state.enabled).isTrue()
        assertThat(state.allows("Kids")).isTrue()
        assertThat(state.allows("News")).isFalse()
        assertThat(manager.authorize("1234")).isNotNull()
    }

    @Test fun `unreadable legacy file holding only keysets starts unlocked`() = runBlocking<Unit> {
        val legacy = FakeLegacy(present = true, values = null, userEntries = 0)
        val prefs = ParentalStorage.open(store(), legacy, TaggingCodec())
        val state = manager(prefs, TaggingCodec()).snapshot()
        assertThat(state.ready).isTrue()
        assertThat(state.recoveryRequired).isFalse()
        assertThat(state.allows("Movies")).isTrue()
        assertThat(legacy.deleted).isTrue()
    }

    @Test fun `unreadable legacy lock stays locked, retries migration, and supports reset`() = runBlocking<Unit> {
        val codec = TaggingCodec()
        val raw = store()
        val legacy = FakeLegacy(present = true, values = null, userEntries = 4)

        val locked = ParentalStorage.open(raw, legacy, codec)
        val manager = manager(locked, codec)
        val state = manager.snapshot()
        assertThat(state.recoveryRequired).isTrue()
        assertThat(state.allows("Kids")).isFalse()
        assertThat(manager.authorize("1234")).isNull()
        assertThat(manager.setPin("1234")).isFalse()
        assertThat(legacy.deleted).isFalse()
        assertThat(raw.getBoolean(ParentalStorage.KEY_MIGRATED, false)).isFalse()

        // Keystore came back on a later process start: the real settings replace the placeholder.
        legacy.values = mapOf("pin_set" to true, "pin_hash" to PinHasher.hash("4321"), "child_lock_enabled" to false)
        val migrated = ParentalStorage.open(raw, legacy, codec)
        assertThat(manager(migrated, codec).snapshot().recoveryRequired).isFalse()
        assertThat(manager(migrated, codec).authorize("4321")).isNotNull()
        assertThat(legacy.deleted).isTrue()
    }

    @Test fun `lost keystore key after migration requires recovery and reset clears the lock`() = runBlocking<Unit> {
        val codec = TaggingCodec()
        val prefs = ParentalStorage.open(store(), FakeLegacy(present = false, values = null), codec)
        val manager = manager(prefs, codec)
        assertThat(manager.setPin("1234")).isTrue()
        manager.setChildLock(true, manager.authorize("1234"))
        assertThat(manager.resetAfterStorageLoss()).isFalse()

        codec.readable = false
        val state = manager.snapshot()
        assertThat(state.recoveryRequired).isTrue()
        assertThat(state.allows("Anything")).isFalse()
        assertThat(manager.authorize("1234")).isNull()

        assertThat(manager.resetAfterStorageLoss()).isTrue()
        val afterReset = manager.snapshot()
        assertThat(afterReset.isPinSet).isFalse()
        assertThat(afterReset.recoveryRequired).isFalse()
        assertThat(afterReset.allows("Anything")).isTrue()
    }
}
