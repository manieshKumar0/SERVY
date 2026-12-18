package com.example.server

import java.io.OutputStream

data class MediaAudioTrackInfo(
    val index: Int,
    val trackNumber: Long = 0L,
    val mimeType: String,
    val codecLabel: String,
    val codecId: String = "",
    val channels: Int,
    val sampleRate: Int,
    val language: String,
    val name: String = "",
    val browserNative: Boolean,
    val serverDecodable: Boolean,
    val codecPrivate: ByteArray? = null,
)

data class MediaVideoTrackInfo(
    val trackNumber: Long = 0L,
    val extractorIndex: Int = -1,
    val codecId: String = "",
    val mimeType: String,
    val codecLabel: String,
    val rfcCodec: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val fps: Double = 24.0,
    val bitDepth: Int = 8,
    val codecPrivate: ByteArray? = null,
    val headerStripBytes: ByteArray? = null,
)

data class MediaSubtitleTrackInfo(
    val id: String,
    val label: String,
    val language: String,
    val format: String,
    val isExternal: Boolean,
    val path: String = "",
    val trackNumber: Long = 0L,
)

data class MediaChapterInfo(
    val title: String,
    val startSeconds: Double,
)

data class MediaInspectResult(
    val durationMs: Long,
    val width: Int = 0,
    val height: Int = 0,
    val audioTracks: List<MediaAudioTrackInfo>,
    val subtitles: List<MediaSubtitleTrackInfo> = emptyList(),
    val chapters: List<MediaChapterInfo> = emptyList(),
    val videoTrack: MediaVideoTrackInfo? = null,
    val containerExt: String = "",
)

interface MediaAudioBridge {
    fun inspect(virtualPath: String): MediaInspectResult?

    fun streamAudioAsWav(
        virtualPath: String,
        trackIndex: Int?,
        startSeconds: Double,
        output: OutputStream,
        trackNumber: Long? = null,
        audioOrdinal: Int? = null,
    ): Boolean

    fun extractSubtitlesAsVtt(
        virtualPath: String,
        trackNumber: Long?,
        externalSubPath: String?,
    ): String? = null

    fun streamCompatVideoAsWebm(
        virtualPath: String,
        startSeconds: Double,
        output: OutputStream,
    ): Boolean = false

    fun planPlayback(virtualPath: String, caps: ClientPlaybackCaps): Pair<MediaInspectResult, PlaybackPlan>? = null

    fun getSegments(virtualPath: String): List<MediaSegmentEntry> = emptyList()

    fun buildFmp4Init(
        virtualPath: String,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
    ): ByteArray? = null

    fun buildFmp4Segment(
        virtualPath: String,
        seqIndex: Int,
        mode: PlaybackMode,
        audioOrdinal: Int,
        copyAudioDirectly: Boolean,
        audioDelayMs: Int = 0,
    ): ByteArray? = null

    fun prewarm(virtualPath: String) {
        val info = inspect(virtualPath) ?: return
        if (info.videoTrack != null) {
            getSegments(virtualPath)
        }
    }
}
