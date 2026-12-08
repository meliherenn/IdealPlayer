package com.idealplayer.app.ui.player

/** Width decisions for touch-player chrome, kept independent from Compose for unit testing. */
internal object MobilePlayerLayoutPolicy {
    private const val EXPANDED_TRANSPORT_MIN_WIDTH_DP = 840f

    fun usesExpandedTransport(widthDp: Float): Boolean {
        return widthDp >= EXPANDED_TRANSPORT_MIN_WIDTH_DP
    }

    /**
     * Expanded transport rows omit the bottom-row Options button in favor of direct track/mode
     * shortcuts, so Options moves to the compact top bar action cluster.
     */
    fun showsTopBarOptionsAction(widthDp: Float): Boolean {
        return usesExpandedTransport(widthDp)
    }

    /**
     * Landscape and expanded touch layouts expose a direct Channel List action in the top bar
     * during live playback so users do not need to rotate back to portrait to switch channels.
     */
    fun showsTopBarChannelListAction(
        widthDp: Float,
        isLandscape: Boolean,
        isLivePlayback: Boolean,
        hasAvailableChannels: Boolean
    ): Boolean {
        return isLivePlayback &&
            hasAvailableChannels &&
            (isLandscape || usesExpandedTransport(widthDp))
    }
}
