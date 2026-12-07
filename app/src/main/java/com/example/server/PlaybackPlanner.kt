package com.example.server

import java.util.Locale

enum class PlaybackMode {
    DIRECT_PLAY,
    REMUX,
    TRANSCODE,
}

data class ClientPlaybackCaps(
    val mseSupported: Boolean = true,
    val nativeHlsSupported: Boolean = false,
    val supportsAvc: Boolean = true,
    val supportsHevc: Boolean = false,
    val supportsHevc10: Boolean = false,
    val supportsVp9: Boolean = false,
    val supportsAv1: Boolean = false,
    val requestedAudioOrdinal: Int? = null,
)

data class PlaybackPlan(
    val mode: PlaybackMode,
    val reason: String,
    val videoCodecRfc: String,
    val audioCodecRfc: String,
    val mimeCodec: String,
    val selectedAudioOrdinal: Int,
    val copyAudioDirectly: Boolean,
)

/**
 * Jellyfin-style playback decision engine:
 * 1. DirectPlay: MP4/M4V/WebM with natively playable video + default native <=2ch audio.
 * 2. Remux (Direct Stream): Supported video codec packed zero-copy + AAC audio into fMP4 segments.
 * 3. Transcode: Unsupported video codec (or 10-bit / HEVC on non-HEVC browser) GPU-transcoded to H.264 + AAC fMP4.
 */
object PlaybackPlanner {

    private val DIRECT_CONTAINERS = setOf("mp4", "m4v", "webm")

    fun decide(inspect: MediaInspectResult?, fileExt: String, caps: ClientPlaybackCaps): PlaybackPlan {
        val ext = fileExt.lowercase(Locale.US)
        val audioTracks = inspect?.audioTracks.orEmpty()
        val chosenOrdinal = chooseAudioOrdinal(audioTracks, caps.requestedAudioOrdinal)
        val chosenAudio = audioTracks.getOrNull(chosenOrdinal)
        val video = inspect?.videoTrack

        if (!caps.mseSupported && !caps.nativeHlsSupported) {
            return PlaybackPlan(
                mode = PlaybackMode.DIRECT_PLAY,
                reason = "Direct Play",
                videoCodecRfc = video?.rfcCodec.orEmpty(),
                audioCodecRfc = "",
                mimeCodec = "",
                selectedAudioOrdinal = chosenOrdinal,
                copyAudioDirectly = false,
            )
        }

        val vMime = video?.mimeType?.lowercase(Locale.US).orEmpty()
        val bitDepth = video?.bitDepth ?: 8
        val canDirectVideo = isVideoSupportedByClient(vMime, bitDepth, caps)

        // Direct Play eligibility: browser-friendly seekable container + supported video + default native stereo audio
        val audioOkForDirectPlay = audioTracks.isEmpty() || (
            chosenOrdinal == 0 &&
                chosenAudio != null &&
                chosenAudio.browserNative &&
                chosenAudio.channels <= 2
            )
        val directContainerOk = when (ext) {
            "mp4", "m4v" -> canDirectVideo && audioOkForDirectPlay
            "webm" -> vMime in setOf("video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "video/av01") && audioOkForDirectPlay
            else -> false
        }
        if (directContainerOk) {
            return PlaybackPlan(
                mode = PlaybackMode.DIRECT_PLAY,
                reason = "Direct Play",
                videoCodecRfc = video?.rfcCodec.orEmpty().ifBlank { "avc1.640028" },
                audioCodecRfc = if (audioTracks.isNotEmpty()) "mp4a.40.2" else "",
                mimeCodec = "",
                selectedAudioOrdinal = chosenOrdinal,
                copyAudioDirectly = true,
            )
        }

        val canCopyAudio = chosenAudio != null &&
            chosenAudio.mimeType.equals("audio/mp4a-latm", ignoreCase = true) &&
            chosenAudio.channels <= 2

        val hasAudio = chosenAudio != null && (chosenAudio.serverDecodable || canCopyAudio)
        val audioRfc = if (hasAudio) "mp4a.40.2" else ""

        // Remux eligibility: fMP4-compatible video codec supported directly by client hardware/browser
        val canRemuxContainerCodec = vMime in setOf(
            "video/avc",
            "video/hevc",
            "video/x-vnd.on2.vp9",
            "video/av01",
        )
        if (canDirectVideo && canRemuxContainerCodec && video != null) {
            val vRfc = video.rfcCodec.ifBlank { ContainerInspector.buildRfcCodecString(vMime, video.codecPrivate, bitDepth) }
            val codecs = listOfNotNull(vRfc.takeIf { it.isNotBlank() }, audioRfc.takeIf { it.isNotBlank() }).joinToString(",")
            val vLabel = video.codecLabel.ifBlank { "Video" }
            val aLabel = when {
                chosenAudio == null -> "Video Only"
                canCopyAudio -> "${chosenAudio.codecLabel} Direct"
                else -> "${chosenAudio.codecLabel} → AAC"
            }
            return PlaybackPlan(
                mode = PlaybackMode.REMUX,
                reason = "Direct Stream · $vLabel · $aLabel",
                videoCodecRfc = vRfc,
                audioCodecRfc = audioRfc,
                mimeCodec = "video/mp4; codecs=\"$codecs\"",
                selectedAudioOrdinal = chosenOrdinal,
                copyAudioDirectly = canCopyAudio,
            )
        }

        // Fallback: Hardware GPU H.264 + AAC Transcode in fMP4
        val vRfc = "avc1.640028"
        val codecs = listOfNotNull(vRfc, audioRfc.takeIf { it.isNotBlank() }).joinToString(",")
        return PlaybackPlan(
            mode = PlaybackMode.TRANSCODE,
            reason = "Transcode · H.264 + AAC",
            videoCodecRfc = vRfc,
            audioCodecRfc = audioRfc,
            mimeCodec = "video/mp4; codecs=\"$codecs\"",
            selectedAudioOrdinal = chosenOrdinal,
            copyAudioDirectly = canCopyAudio,
        )
    }

    private fun chooseAudioOrdinal(tracks: List<MediaAudioTrackInfo>, requested: Int?): Int {
        if (tracks.isEmpty()) return -1
        if (requested != null && requested in tracks.indices) return requested
        val firstDecodable = tracks.indexOfFirst { it.serverDecodable || it.browserNative }
        return if (firstDecodable >= 0) firstDecodable else 0
    }

    private fun isVideoSupportedByClient(mime: String, bitDepth: Int, caps: ClientPlaybackCaps): Boolean =
        when (mime.lowercase(Locale.US)) {
            "video/avc" -> caps.supportsAvc && bitDepth <= 8
            "video/hevc" -> if (bitDepth >= 10) caps.supportsHevc10 else caps.supportsHevc
            "video/x-vnd.on2.vp9" -> caps.supportsVp9
            "video/av01" -> caps.supportsAv1
            else -> false
        }
}
