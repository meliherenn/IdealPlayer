package com.idealplayer.app.ui.player

import com.google.common.truth.Truth.assertThat
import com.idealplayer.app.core.player.TrackInfo
import com.idealplayer.app.core.player.TrackKind
import org.junit.Test
import java.util.Locale

class PlayerTrackFormatterTest {

    private val turkishStrings = TrackDisplayStrings(
        audioFallbackFormat = { ordinal -> "Ses $ordinal" },
        subtitleFallbackFormat = { ordinal -> "Altyazı $ordinal" },
        qualifierDefault = "Varsayılan",
        qualifierForced = "Zorunlu",
        qualifierHearingImpaired = "İşitme engelli",
        roleDub = "Dublaj",
        roleCommentary = "Yorum",
        roleAudioDescription = "Sesli betimleme",
        channelsFormat = { count -> "$count kanal" }
    )

    private val englishStrings = TrackDisplayStrings(
        audioFallbackFormat = { ordinal -> "Audio $ordinal" },
        subtitleFallbackFormat = { ordinal -> "Subtitle $ordinal" },
        qualifierDefault = "Default",
        qualifierForced = "Forced",
        qualifierHearingImpaired = "CC",
        roleDub = "Dub",
        roleCommentary = "Commentary",
        roleAudioDescription = "Audio description",
        channelsFormat = { count -> "${count}ch" }
    )

    private val turkishLocale = Locale.forLanguageTag("tr")
    private val englishLocale = Locale.ENGLISH

    @Test
    fun `raw language codes resolve to localized display names when no provider label exists`() {
        val tracks = listOf(
            TrackInfo(index = 0, name = "tr (Default)", language = "tr", isDefault = true),
            TrackInfo(index = 1, name = "eng", language = "eng"),
            TrackInfo(index = 2, name = "ger", language = "ger")
        )

        val formattedTr = formatTrackList(tracks, TrackKind.SUBTITLE, turkishStrings, turkishLocale)
        assertThat(formattedTr.map(FormattedTrack::title)).containsExactly(
            "Türkçe (Varsayılan)",
            "İngilizce",
            "Almanca"
        ).inOrder()
        assertThat(formattedTr.map(FormattedTrack::subtitle)).containsExactly(null, null, null)

        val formattedEn = formatTrackList(tracks, TrackKind.SUBTITLE, englishStrings, englishLocale)
        assertThat(formattedEn.map(FormattedTrack::title)).containsExactly(
            "Turkish (Default)",
            "English",
            "German"
        ).inOrder()
        assertThat(formattedEn.map(FormattedTrack::subtitle)).containsExactly(null, null, null)
    }

    @Test
    fun `qualifiers and roles are localized from string lookups`() {
        val subtitle = TrackInfo(
            index = 0,
            name = "tr (Default, Forced, CC)",
            language = "tur",
            isDefault = true,
            isForced = true,
            isHearingImpaired = true
        )
        val audio = TrackInfo(
            index = 1,
            name = "tr (Dub, Commentary)",
            language = "tr",
            role = "Dub, Commentary"
        )

        val formattedSubTr = formatTrackList(listOf(subtitle), TrackKind.SUBTITLE, turkishStrings, turkishLocale).single()
        assertThat(formattedSubTr.title).isEqualTo("Türkçe (Varsayılan, Zorunlu, İşitme engelli)")

        val formattedAudioTr = formatTrackList(listOf(audio), TrackKind.AUDIO, turkishStrings, turkishLocale).single()
        assertThat(formattedAudioTr.title).isEqualTo("Türkçe (Dublaj, Yorum)")

        val formattedSubEn = formatTrackList(listOf(subtitle), TrackKind.SUBTITLE, englishStrings, englishLocale).single()
        assertThat(formattedSubEn.title).isEqualTo("Turkish (Default, Forced, CC)")
    }

    @Test
    fun `missing language and generic engine or vlc labels use localized fallbacks`() {
        val audioTracks = listOf(
            TrackInfo(index = 0, name = "Audio 1", language = "", providerLabel = ""),
            TrackInfo(index = 1, name = "Track 2", language = "und", providerLabel = "Track 2")
        )
        val subtitleTracks = listOf(
            TrackInfo(index = 0, name = "Subtitle 1", language = "und")
        )

        val formattedAudioTr = formatTrackList(audioTracks, TrackKind.AUDIO, turkishStrings, turkishLocale)
        assertThat(formattedAudioTr.map(FormattedTrack::title)).containsExactly("Ses 1", "Ses 2").inOrder()

        val formattedSubTr = formatTrackList(subtitleTracks, TrackKind.SUBTITLE, turkishStrings, turkishLocale)
        assertThat(formattedSubTr.map(FormattedTrack::title)).containsExactly("Altyazı 1")

        val formattedAudioEn = formatTrackList(audioTracks, TrackKind.AUDIO, englishStrings, englishLocale)
        assertThat(formattedAudioEn.map(FormattedTrack::title)).containsExactly("Audio 1", "Audio 2").inOrder()
    }

    @Test
    fun `vlc generic Track label yields to localized language when metadata provides one`() {
        val track = TrackInfo(
            index = 3,
            name = "Track 1",
            language = "tur",
            providerLabel = "Track 1"
        )

        val formatted = formatTrackList(listOf(track), TrackKind.AUDIO, turkishStrings, turkishLocale).single()
        assertThat(formatted.title).isEqualTo("Türkçe")
        assertThat(formatted.subtitle).isNull()
    }

    @Test
    fun `custom provider label stays primary and shows localized language as subtitle`() {
        val track = TrackInfo(
            index = 0,
            name = "Original",
            language = "en",
            providerLabel = "Original"
        )

        val formatted = formatTrackList(listOf(track), TrackKind.AUDIO, turkishStrings, turkishLocale).single()
        assertThat(formatted.title).isEqualTo("Original")
        assertThat(formatted.subtitle).isEqualTo("İngilizce")
    }

    @Test
    fun `audio description flag surfaces localized subtitle without duplicating role text`() {
        val withoutRole = TrackInfo(
            index = 0,
            name = "en",
            language = "en",
            isAudioDescription = true
        )
        val withRole = TrackInfo(
            index = 1,
            name = "en (Audio description)",
            language = "en",
            role = "Audio description",
            isAudioDescription = true
        )

        val formatted = formatTrackList(
            listOf(withoutRole, withRole),
            TrackKind.AUDIO,
            turkishStrings,
            turkishLocale
        )
        assertThat(formatted[0].title).isEqualTo("İngilizce")
        assertThat(formatted[0].subtitle).isEqualTo("Sesli betimleme")
        assertThat(formatted[1].title).isEqualTo("İngilizce (Sesli betimleme)")
        assertThat(formatted[1].subtitle).isNull()
    }

    @Test
    fun `duplicate tracks disambiguate with codec and localized channels or deterministic numbers`() {
        val audioTracks = listOf(
            TrackInfo(index = 10, name = "en", language = "en", codec = "aac", channelCount = 2),
            TrackInfo(index = 11, name = "en", language = "en", codec = "ac3", channelCount = 6)
        )
        val subtitleTracks = listOf(
            TrackInfo(index = 0, name = "tr", language = "tr", codec = "application/x-subrip"),
            TrackInfo(index = 1, name = "tr", language = "tr", codec = "application/x-subrip"),
            TrackInfo(index = 2, name = "en", language = "en", codec = "application/x-subrip")
        )

        val formattedAudioTr = formatTrackList(audioTracks, TrackKind.AUDIO, turkishStrings, turkishLocale)
        assertThat(formattedAudioTr.map(FormattedTrack::title)).containsExactly(
            "İngilizce • AAC • 2 kanal",
            "İngilizce • AC3 • 6 kanal"
        ).inOrder()

        val formattedSubTr = formatTrackList(subtitleTracks, TrackKind.SUBTITLE, turkishStrings, turkishLocale)
        assertThat(formattedSubTr.map(FormattedTrack::title)).containsExactly(
            "Türkçe • #1",
            "Türkçe • #2",
            "İngilizce"
        ).inOrder()
    }
}
