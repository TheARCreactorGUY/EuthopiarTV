package com.euthopiar.ui.player

import android.app.ActivityManager
import android.content.Context
import android.net.Uri
import android.os.Handler
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.ChannelMixingAudioProcessor
import androidx.media3.common.audio.ChannelMixingMatrix
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioCapabilities
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor
import com.euthopiar.core.model.DrmConfig
import com.euthopiar.core.model.SubtitleTrack
import java.io.File
import java.io.FileInputStream

/**
 * Pure Media3 / ExoPlayer configuration factory helpers extracted from [PlayerViewModel]
 * to isolate audio channel mixing matrices, memory-capped buffering, track selector defaults,
 * and local file container sniffing.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal object PlayerExoConfigHelper {

    fun createAdaptiveLoadControl(context: Context, bufferMb: Int): DefaultLoadControl {
        // Clamp buffer size strictly by app Java heap limit (memoryClass), NOT total system RAM,
        // so devices with a 256MB ART heap cap never allocate 100MB of ExoPlayer byte[] buffers.
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val heapClassMb = actManager?.memoryClass ?: 192
        val maxRamBytes = when {
            heapClassMb >= 512 -> 64 * 1024 * 1024
            heapClassMb >= 384 -> 48 * 1024 * 1024
            heapClassMb >= 256 -> 32 * 1024 * 1024
            else -> 20 * 1024 * 1024
        }
        val requestedBytes = bufferMb.coerceIn(16, 100) * 1024 * 1024
        val targetBytes = requestedBytes.coerceAtMost(maxRamBytes)
        val bufferScale = bufferMb.coerceIn(16, 100) / 50f
        val minBufferMs = (20_000 * bufferScale).toInt().coerceIn(10_000, 45_000)
        val maxBufferMs = (50_000 * bufferScale).toInt().coerceIn(25_000, 100_000)

        return DefaultLoadControl.Builder()
            .setTargetBufferBytes(targetBytes)
            .setBufferDurationsMs(
                minBufferMs,
                maxBufferMs,
                1_500,
                3_000
            )
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(15_000, true)
            .build()
    }

    fun createChannelMixingAudioProcessor(): ChannelMixingAudioProcessor {
        // Register normalized matrices for ALL channel counts 1..8 so ChannelMixingAudioProcessor
        // NEVER clips multi-channel surround downmixes or throws UnhandledAudioFormatException.
        return ChannelMixingAudioProcessor().apply {
            putChannelMixingMatrix(ChannelMixingMatrix.create(1, 2))
            putChannelMixingMatrix(ChannelMixingMatrix.create(2, 2))
            putChannelMixingMatrix(
                ChannelMixingMatrix(
                    3, 2,
                    floatArrayOf(
                        0.7071f, 0.0f,
                        0.0f, 0.7071f,
                        0.5f, 0.5f
                    )
                )
            )
            putChannelMixingMatrix(
                ChannelMixingMatrix(
                    4, 2,
                    floatArrayOf(
                        0.7071f, 0.0f,
                        0.0f, 0.7071f,
                        0.5f, 0.0f,
                        0.0f, 0.5f
                    )
                )
            )
            putChannelMixingMatrix(
                ChannelMixingMatrix(
                    5, 2,
                    floatArrayOf(
                        0.5858f, 0.0f,
                        0.0f, 0.5858f,
                        0.4142f, 0.4142f,
                        0.4142f, 0.0f,
                        0.0f, 0.4142f
                    )
                )
            )
            putChannelMixingMatrix(
                ChannelMixingMatrix(
                    6, 2,
                    floatArrayOf(
                        0.5858f, 0.0f,
                        0.0f, 0.5858f,
                        0.4142f, 0.4142f,
                        0.0f, 0.0f,
                        0.4142f, 0.0f,
                        0.0f, 0.4142f
                    )
                )
            )
            putChannelMixingMatrix(
                ChannelMixingMatrix(
                    7, 2,
                    floatArrayOf(
                        0.55f, 0.0f,
                        0.0f, 0.55f,
                        0.3889f, 0.3889f,
                        0.0f, 0.0f,
                        0.275f, 0.275f,
                        0.3889f, 0.0f,
                        0.0f, 0.3889f
                    )
                )
            )
            putChannelMixingMatrix(
                ChannelMixingMatrix(
                    8, 2,
                    floatArrayOf(
                        0.55f, 0.0f,
                        0.0f, 0.55f,
                        0.3889f, 0.3889f,
                        0.0f, 0.0f,
                        0.275f, 0.0f,
                        0.0f, 0.275f,
                        0.3889f, 0.0f,
                        0.0f, 0.3889f
                    )
                )
            )
        }
    }

    fun createRenderersFactory(
        context: Context,
        audioPassthrough: Boolean,
        hwAccel: Boolean
    ): DefaultRenderersFactory = createRenderersFactory(
        context = context,
        audioPassthrough = audioPassthrough,
        videoDecoderMode = if (hwAccel) VideoDecoderMode.AUTO else VideoDecoderMode.SOFTWARE,
        audioDecoderMode = if (hwAccel) AudioDecoderMode.AUTO else AudioDecoderMode.FFMPEG
    )

    fun createRenderersFactory(
        context: Context,
        audioPassthrough: Boolean,
        videoDecoderMode: VideoDecoderMode = VideoDecoderMode.AUTO,
        audioDecoderMode: AudioDecoderMode = AudioDecoderMode.AUTO
    ): DefaultRenderersFactory {
        return object : DefaultRenderersFactory(context) {
            override fun buildAudioRenderers(
                context: Context,
                extensionRendererMode: Int,
                mediaCodecSelector: MediaCodecSelector,
                enableDecoderFallback: Boolean,
                audioSink: AudioSink,
                eventHandler: Handler,
                eventListener: AudioRendererEventListener,
                out: ArrayList<Renderer>
            ) {
                super.buildAudioRenderers(
                    context,
                    extensionRendererMode,
                    mediaCodecSelector,
                    true,
                    audioSink,
                    eventHandler,
                    eventListener,
                    out
                )
                // Register FfmpegAudioRenderer according to AudioDecoderMode (type-safe check avoids R8 obfuscation)
                val existingFfmpegIndex = out.indexOfFirst {
                    it is androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
                }
                val preferFfmpeg = audioDecoderMode == AudioDecoderMode.FFMPEG
                val allowFfmpeg = audioDecoderMode != AudioDecoderMode.SYSTEM
                if (allowFfmpeg) {
                    if (existingFfmpegIndex < 0) {
                        try {
                            val ffmpegRenderer = androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer(
                                eventHandler,
                                eventListener,
                                audioSink
                            )
                            if (preferFfmpeg) {
                                out.add(0, ffmpegRenderer)
                            } else {
                                out.add(ffmpegRenderer)
                            }
                        } catch (t: Throwable) {
                            android.util.Log.w("PlayerExoConfigHelper", "Could not instantiate FfmpegAudioRenderer: ${t.message}")
                        }
                    } else if (preferFfmpeg && existingFfmpegIndex > 0) {
                        val ffmpeg = out.removeAt(existingFfmpegIndex)
                        out.add(0, ffmpeg)
                    }
                }
            }

            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean
            ): AudioSink {
                val channelMixingAudioProcessor = createChannelMixingAudioProcessor()
                return DefaultAudioSink.Builder(context)
                    .setAudioCapabilities(
                        if (audioPassthrough) AudioCapabilities.getCapabilities(context)
                        else AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES
                    )
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(false)
                    .setAudioProcessors(arrayOf(channelMixingAudioProcessor))
                    .build()
            }
        }.apply {
            setMediaCodecSelector(VideoDecoderMediaCodecSelector(videoDecoderMode))
            when (audioDecoderMode) {
                AudioDecoderMode.FFMPEG -> setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
                AudioDecoderMode.SYSTEM -> setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_OFF)
                AudioDecoderMode.AUTO -> setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            }
            setEnableDecoderFallback(true)
            setEnableAudioTrackPlaybackParams(false)
        }
    }

    fun createTrackSelector(
        context: Context,
        preferredAudioLanguage: String? = null,
        preferredSubtitleLanguage: String = "en"
    ): DefaultTrackSelector {
        return DefaultTrackSelector(context).apply {
            val paramsBuilder = buildUponParameters()
                .setAllowInvalidateSelectionsOnRendererCapabilitiesChange(true)
                .setAllowVideoMixedMimeTypeAdaptiveness(true)
                .setAllowVideoNonSeamlessAdaptiveness(true)
                .setAllowAudioMixedMimeTypeAdaptiveness(true)
                .setAllowAudioMixedChannelCountAdaptiveness(true)
            preferredAudioLanguage?.takeIf { it.isNotBlank() && it != "auto" }?.let {
                paramsBuilder.setPreferredAudioLanguage(it)
            }
            when (preferredSubtitleLanguage.lowercase()) {
                "off" -> paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                "auto", "" -> paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                else -> paramsBuilder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .setPreferredTextLanguage(preferredSubtitleLanguage)
            }
            setParameters(paramsBuilder)
        }
    }

    fun createDefaultExtractorsFactory(): DefaultExtractorsFactory {
        return DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setConstantBitrateSeekingAlwaysEnabled(true)
            .setTsExtractorFlags(
                DefaultTsPayloadReaderFactory.FLAG_ENABLE_HDMV_DTS_AUDIO_STREAMS or
                    DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                    DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
            )
            .setTsExtractorTimestampSearchBytes(1500 * TsExtractor.TS_PACKET_SIZE)
    }

    fun buildSubtitleConfigurations(subtitles: List<SubtitleTrack>): List<MediaItem.SubtitleConfiguration> {
        return subtitles.map { sub ->
            val urlClean = sub.url.substringBefore('?').substringBefore('#').lowercase()
            val mimeType = when {
                urlClean.endsWith(".vtt") || sub.url.contains(".vtt", ignoreCase = true) -> MimeTypes.TEXT_VTT
                urlClean.endsWith(".ass") || sub.url.contains(".ass", ignoreCase = true) -> MimeTypes.TEXT_SSA
                urlClean.endsWith(".ssa") || sub.url.contains(".ssa", ignoreCase = true) -> MimeTypes.TEXT_SSA
                urlClean.endsWith(".ttml") || urlClean.endsWith(".xml") || sub.url.contains(".ttml", ignoreCase = true) -> MimeTypes.APPLICATION_TTML
                else -> MimeTypes.APPLICATION_SUBRIP
            }
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(sub.url))
                .setMimeType(mimeType)
                .setLanguage(sub.language)
                .setLabel(sub.name ?: sub.language)
                .setSelectionFlags(0)
                .build()
        }
    }

    fun detectLocalMediaMimeType(cleanStreamUrl: String): String? {
        val cleanUrlPath = cleanStreamUrl.substringBefore('?').substringBefore('#')
        if (cleanUrlPath.endsWith(".m3u8", ignoreCase = true) || cleanUrlPath.endsWith(".m3u", ignoreCase = true)) {
            return null
        }
        return try {
            val filePath = if (cleanStreamUrl.startsWith("file://")) {
                Uri.parse(cleanStreamUrl).path ?: cleanStreamUrl.removePrefix("file://")
            } else {
                cleanStreamUrl
            }
            val localFileOnDisk = File(filePath)
            if (localFileOnDisk.exists() && localFileOnDisk.length() >= 188) {
                val headerBytes = ByteArray(188)
                FileInputStream(localFileOnDisk).use { it.read(headerBytes) }
                val headerStr = String(headerBytes, Charsets.ISO_8859_1)
                if (headerStr.startsWith("#EXTM3U")) {
                    return null
                }
                when {
                    headerBytes[0] == 0x1A.toByte() && headerBytes[1] == 0x45.toByte() &&
                        headerBytes[2] == 0xDF.toByte() && headerBytes[3] == 0xA3.toByte() -> MimeTypes.VIDEO_MATROSKA
                    headerBytes[0] == 0x47.toByte() -> MimeTypes.VIDEO_MP2T
                    headerStr.contains("ftyp") || headerStr.contains("moov") || headerStr.contains("moof") -> MimeTypes.VIDEO_MP4
                    else -> null
                }
            } else {
                null
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun buildDrmConfiguration(drm: DrmConfig): MediaItem.DrmConfiguration {
        val schemeUuid = when (drm.scheme.lowercase()) {
            "widevine" -> C.WIDEVINE_UUID
            "playready" -> C.PLAYREADY_UUID
            else -> C.CLEARKEY_UUID
        }
        val drmBuilder = MediaItem.DrmConfiguration.Builder(schemeUuid)
        if (!drm.licenseUrl.isNullOrBlank()) {
            drmBuilder.setLicenseUri(drm.licenseUrl)
        }
        if (drm.headers.isNotEmpty()) {
            drmBuilder.setLicenseRequestHeaders(drm.headers)
        }
        return drmBuilder.build()
    }
}
