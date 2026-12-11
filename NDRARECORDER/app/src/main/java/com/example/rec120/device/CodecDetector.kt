package com.example.rec120.device

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build

data class CodecCapabilityResult(
    val mimeType: String,
    val codecName: String,
    val isHardwareAccelerated: Boolean,
    val maxSupportedWidth: Int,
    val maxSupportedHeight: Int,
    val maxFrameRateAt1080p: Int,
    val supportedBitrateMinBps: Int,
    val supportedBitrateMaxBps: Int,
    val negotiatedWidth: Int = 1920,
    val negotiatedHeight: Int = 1080,
    val negotiatedFps: Int = 60,
    val fallbackReason: String? = null
)

/**
 * Pure descriptor used for deterministic JVM unit testing of codec selection & fallback rules.
 */
data class CodecCandidateProfile(
    val mimeType: String,
    val codecName: String,
    val isHardwareAccelerated: Boolean,
    val supportsSurface: Boolean,
    val maxSupportedWidth: Int,
    val maxSupportedHeight: Int,
    val widthAlignment: Int = 2,
    val heightAlignment: Int = 2,
    val maxFrameRateForTarget: Int,
    val maxFrameRateAt1080p: Int = maxFrameRateForTarget,
    val supportedBitrateMinBps: Int = 500_000,
    val supportedBitrateMaxBps: Int = 50_000_000,
    val sizeSupported: Boolean,
    val rateSupported: Boolean
)

class CodecDetector {

    companion object {
        fun alignTo(value: Int, alignment: Int): Int {
            val align = alignment.coerceAtLeast(2)
            return ((value + align / 2) / align * align).coerceAtLeast(align)
        }

        fun selectFromProfiles(
            profiles: List<CodecCandidateProfile>,
            preferHevc: Boolean,
            preferHardware: Boolean,
            targetWidth: Int,
            targetHeight: Int,
            targetFps: Int
        ): CodecCapabilityResult? {
            val surfaceProfiles = profiles.filter { it.supportsSurface }
            if (surfaceProfiles.isEmpty()) return null

            val primaryMime = if (preferHevc) {
                MediaFormat.MIMETYPE_VIDEO_HEVC
            } else {
                MediaFormat.MIMETYPE_VIDEO_AVC
            }
            val secondaryMime = if (preferHevc) {
                MediaFormat.MIMETYPE_VIDEO_AVC
            } else {
                MediaFormat.MIMETYPE_VIDEO_HEVC
            }

            fun toResult(
                p: CodecCandidateProfile,
                width: Int,
                height: Int,
                fps: Int,
                reason: String?
            ): CodecCapabilityResult {
                return CodecCapabilityResult(
                    mimeType = p.mimeType,
                    codecName = p.codecName,
                    isHardwareAccelerated = p.isHardwareAccelerated,
                    maxSupportedWidth = p.maxSupportedWidth,
                    maxSupportedHeight = p.maxSupportedHeight,
                    maxFrameRateAt1080p = p.maxFrameRateAt1080p,
                    supportedBitrateMinBps = p.supportedBitrateMinBps,
                    supportedBitrateMaxBps = p.supportedBitrateMaxBps,
                    negotiatedWidth = alignTo(width, p.widthAlignment).coerceAtMost(p.maxSupportedWidth),
                    negotiatedHeight = alignTo(height, p.heightAlignment).coerceAtMost(p.maxSupportedHeight),
                    negotiatedFps = fps.coerceIn(15, p.maxFrameRateForTarget.coerceAtLeast(15)),
                    fallbackReason = reason
                )
            }

            // 1. Primary MIME + hardware preference + size + FPS
            surfaceProfiles.firstOrNull {
                it.mimeType.equals(primaryMime, true) &&
                    (!preferHardware || it.isHardwareAccelerated) &&
                    it.sizeSupported &&
                    it.rateSupported
            }?.let { return toResult(it, targetWidth, targetHeight, targetFps, null) }

            // 2. Fallback to AVC (or HEVC) with hardware preference + size + FPS
            surfaceProfiles.firstOrNull {
                it.mimeType.equals(secondaryMime, true) &&
                    (!preferHardware || it.isHardwareAccelerated) &&
                    it.sizeSupported &&
                    it.rateSupported
            }?.let {
                val reason = if (preferHevc) {
                    "HEVC tidak mendukung ${targetWidth}x${targetHeight} @ $targetFps FPS; fallback ke H.264/AVC."
                } else {
                    "Fallback ke ${it.codecName}"
                }
                return toResult(it, targetWidth, targetHeight, targetFps, reason)
            }

            // 3. Hardware encoder matching size with clamped FPS
            surfaceProfiles.firstOrNull {
                (!preferHardware || it.isHardwareAccelerated) && it.sizeSupported
            }?.let {
                val clampedFps = it.maxFrameRateForTarget.coerceIn(30, targetFps)
                val reason = "Encoder ${it.mimeType} mendukung ukuran ${targetWidth}x${targetHeight} hingga $clampedFps FPS."
                return toResult(it, targetWidth, targetHeight, clampedFps, reason)
            }

            // 4. Software fallback matching size + FPS, then size only
            surfaceProfiles.firstOrNull { it.sizeSupported && it.rateSupported }?.let {
                return toResult(
                    it,
                    targetWidth,
                    targetHeight,
                    targetFps,
                    "Hardware encoder tidak tersedia; fallback ke software encoder ${it.codecName}."
                )
            }

            surfaceProfiles.firstOrNull { it.sizeSupported }?.let {
                val clampedFps = it.maxFrameRateForTarget.coerceIn(30, targetFps)
                return toResult(
                    it,
                    targetWidth,
                    targetHeight,
                    clampedFps,
                    "Fallback ke ${it.codecName} ($clampedFps FPS)."
                )
            }

            // 5. Safe 720p/AVC floor when target resolution exceeds encoder upper bound
            val safeFloor = surfaceProfiles.firstOrNull {
                it.mimeType.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true)
            } ?: surfaceProfiles.first()
            val landscape = targetWidth >= targetHeight
            val safeW = (if (landscape) 1280 else 720).coerceAtMost(safeFloor.maxSupportedWidth)
            val safeH = (if (landscape) 720 else 1280).coerceAtMost(safeFloor.maxSupportedHeight)
            val safeFps = minOf(targetFps, safeFloor.maxFrameRateForTarget).coerceIn(30, 60)
            return toResult(
                safeFloor,
                safeW,
                safeH,
                safeFps,
                "Resolusi/FPS melebihi batas encoder; fallback aman ke ${safeW}x${safeH} @ $safeFps FPS."
            )
        }
    }

    fun detectBestVideoEncoder(
        preferHevc: Boolean,
        preferHardware: Boolean,
        targetWidth: Int,
        targetHeight: Int,
        targetFps: Int
    ): CodecCapabilityResult? {
        val profiles = collectProfiles(targetWidth, targetHeight, targetFps)
        return selectFromProfiles(
            profiles = profiles,
            preferHevc = preferHevc,
            preferHardware = preferHardware,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            targetFps = targetFps
        )
    }

    fun detectFallbackAvcEncoder(
        targetWidth: Int,
        targetHeight: Int,
        targetFps: Int,
        preferHardware: Boolean
    ): CodecCapabilityResult? {
        val avcProfiles = collectProfiles(targetWidth, targetHeight, targetFps)
            .filter { it.mimeType.equals(MediaFormat.MIMETYPE_VIDEO_AVC, ignoreCase = true) }
        return selectFromProfiles(
            profiles = avcProfiles,
            preferHevc = false,
            preferHardware = preferHardware,
            targetWidth = targetWidth,
            targetHeight = targetHeight,
            targetFps = targetFps
        )
    }

    fun inspectCodec(mimeType: String, width: Int = 1920, height: Int = 1080): CodecCapabilityResult? {
        val profiles = collectProfiles(width, height, 60)
            .filter { it.mimeType.equals(mimeType, ignoreCase = true) }
        return selectFromProfiles(
            profiles = profiles,
            preferHevc = mimeType.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, ignoreCase = true),
            preferHardware = true,
            targetWidth = width,
            targetHeight = height,
            targetFps = 60
        )
    }

    private fun collectProfiles(
        targetWidth: Int,
        targetHeight: Int,
        targetFps: Int
    ): List<CodecCandidateProfile> {
        val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
        val result = mutableListOf<CodecCandidateProfile>()

        for (info in list.codecInfos) {
            if (!info.isEncoder) continue
            for (mime in listOf(MediaFormat.MIMETYPE_VIDEO_HEVC, MediaFormat.MIMETYPE_VIDEO_AVC)) {
                if (!info.supportedTypes.any { it.equals(mime, ignoreCase = true) }) continue
                val caps = runCatching { info.getCapabilitiesForType(mime) }.getOrNull() ?: continue
                val videoCaps = caps.videoCapabilities ?: continue

                val isHw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    info.isHardwareAccelerated
                } else {
                    !info.name.startsWith("OMX.google.", ignoreCase = true) &&
                        !info.name.startsWith("c2.android.", ignoreCase = true)
                }

                val supportsSurface = caps.colorFormats.contains(
                    MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface
                )

                val wAlign = videoCaps.widthAlignment.coerceAtLeast(2)
                val hAlign = videoCaps.heightAlignment.coerceAtLeast(2)
                val alignedW = alignTo(targetWidth, wAlign)
                val alignedH = alignTo(targetHeight, hAlign)

                val sizeSupported = videoCaps.isSizeSupported(alignedW, alignedH)
                val rateSupported = if (sizeSupported) {
                    videoCaps.areSizeAndRateSupported(alignedW, alignedH, targetFps.toDouble())
                } else {
                    false
                }

                val maxTargetFps = if (sizeSupported) {
                    runCatching {
                        videoCaps.getSupportedFrameRatesFor(alignedW, alignedH).upper.toInt()
                    }.getOrDefault(60)
                } else {
                    60
                }

                val max1080Fps = if (videoCaps.isSizeSupported(1920, 1080)) {
                    runCatching {
                        videoCaps.getSupportedFrameRatesFor(1920, 1080).upper.toInt()
                    }.getOrDefault(60)
                } else {
                    maxTargetFps
                }

                result.add(
                    CodecCandidateProfile(
                        mimeType = mime,
                        codecName = info.name,
                        isHardwareAccelerated = isHw,
                        supportsSurface = supportsSurface,
                        maxSupportedWidth = videoCaps.supportedWidths.upper,
                        maxSupportedHeight = videoCaps.supportedHeights.upper,
                        widthAlignment = wAlign,
                        heightAlignment = hAlign,
                        maxFrameRateForTarget = maxTargetFps,
                        maxFrameRateAt1080p = max1080Fps,
                        supportedBitrateMinBps = videoCaps.bitrateRange.lower,
                        supportedBitrateMaxBps = videoCaps.bitrateRange.upper,
                        sizeSupported = sizeSupported,
                        rateSupported = rateSupported
                    )
                )
            }
        }
        return result
    }
}
