import {
  CodecPreference,
  CodecSupportInfo,
  DeviceCapabilities,
  FpsOption,
  PresetEvaluation,
  SmartPresetId,
  StorageQuotaInfo,
} from '../types/recorder';
import { computeRecommendedBitrateMbps } from './configDefaults';

interface CandidateCodec {
  id: string;
  label: string;
  mimeType: string;
  extension: 'mp4' | 'webm';
  webCodecsString: string;
}

const CANDIDATE_CODECS: CandidateCodec[] = [
  {
    id: 'hevc_mp4',
    label: 'H.265 / HEVC (MP4)',
    mimeType: 'video/mp4;codecs=hvc1.1.6.L120.90,mp4a.40.2',
    extension: 'mp4',
    webCodecsString: 'hvc1.1.6.L120.90',
  },
  {
    id: 'hevc_hev1_mp4',
    label: 'H.265 / HEVC (MP4)',
    mimeType: 'video/mp4;codecs=hev1.1.6.L120.90,mp4a.40.2',
    extension: 'mp4',
    webCodecsString: 'hev1.1.6.L120.90',
  },
  {
    id: 'h264_mp4',
    label: 'H.264 / AVC (MP4)',
    mimeType: 'video/mp4;codecs=avc1.640028,mp4a.40.2',
    extension: 'mp4',
    webCodecsString: 'avc1.640028',
  },
  {
    id: 'h264_baseline_mp4',
    label: 'H.264 / AVC Baseline (MP4)',
    mimeType: 'video/mp4;codecs=avc1.42E01E,mp4a.40.2',
    extension: 'mp4',
    webCodecsString: 'avc1.42E01E',
  },
  {
    id: 'h264_webm',
    label: 'H.264 / AVC (WebM)',
    mimeType: 'video/webm;codecs=h264,opus',
    extension: 'webm',
    webCodecsString: 'avc1.42E01E',
  },
  {
    id: 'vp9_webm',
    label: 'VP9 (WebM)',
    mimeType: 'video/webm;codecs=vp9,opus',
    extension: 'webm',
    webCodecsString: 'vp09.00.41.08',
  },
  {
    id: 'av1_webm',
    label: 'AV1 (WebM)',
    mimeType: 'video/webm;codecs=av01.0.08M.08,opus',
    extension: 'webm',
    webCodecsString: 'av01.0.08M.08',
  },
  {
    id: 'vp8_webm',
    label: 'VP8 (WebM)',
    mimeType: 'video/webm;codecs=vp8,opus',
    extension: 'webm',
    webCodecsString: 'vp8',
  },
];

export async function measureDisplayRefreshRate(sampleCount = 30): Promise<number> {
  if (typeof window === 'undefined' || typeof window.requestAnimationFrame !== 'function') {
    return 60;
  }

  return new Promise((resolve) => {
    const timestamps: number[] = [];
    let rafId = 0;

    const timeoutId = window.setTimeout(() => {
      window.cancelAnimationFrame(rafId);
      resolve(60);
    }, 1200);

    const step = (ts: number) => {
      timestamps.push(ts);
      if (timestamps.length < sampleCount) {
        rafId = window.requestAnimationFrame(step);
        return;
      }

      window.clearTimeout(timeoutId);
      const deltas: number[] = [];
      for (let i = 1; i < timestamps.length; i++) {
        const dt = timestamps[i] - timestamps[i - 1];
        if (dt > 2 && dt < 100) {
          deltas.push(dt);
        }
      }
      if (deltas.length < 5) {
        resolve(60);
        return;
      }

      deltas.sort((a, b) => a - b);
      const medianDelta = deltas[Math.floor(deltas.length / 2)];
      const rawHz = 1000 / medianDelta;

      // Snap to standard panel refresh rates if within tolerance
      const standardRates = [30, 50, 60, 75, 90, 120, 144, 165, 240];
      let snapped = Math.round(rawHz);
      for (const rate of standardRates) {
        if (Math.abs(rawHz - rate) <= 4) {
          snapped = rate;
          break;
        }
      }
      resolve(Math.max(30, snapped));
    };

    rafId = window.requestAnimationFrame(step);
  });
}

async function probeCodecHardwareSupport(
  codecString: string,
  preferHardware: boolean
): Promise<boolean | null> {
  try {
    const VideoEncoderCtor = (
      window as unknown as {
        VideoEncoder?: {
          isConfigSupported: (cfg: Record<string, unknown>) => Promise<{ supported?: boolean }>;
        };
      }
    ).VideoEncoder;
    if (!VideoEncoderCtor || typeof VideoEncoderCtor.isConfigSupported !== 'function') {
      return null;
    }

    const res = await VideoEncoderCtor.isConfigSupported({
      codec: codecString,
      width: 1920,
      height: 1080,
      bitrate: 12_000_000,
      framerate: 60,
      hardwareAcceleration: preferHardware ? 'prefer-hardware' : 'no-preference',
    });
    return Boolean(res?.supported);
  } catch {
    return null;
  }
}

export async function probeSupportedCodecs(preferHardware = true): Promise<CodecSupportInfo[]> {
  const hasMediaRecorder = typeof window !== 'undefined' && typeof window.MediaRecorder !== 'undefined';

  const results = await Promise.all(
    CANDIDATE_CODECS.map(async (item) => {
      const supported = hasMediaRecorder && MediaRecorder.isTypeSupported(item.mimeType);
      const hardwareAccelerated = supported
        ? await probeCodecHardwareSupport(item.webCodecsString, preferHardware)
        : null;
      return {
        id: item.id,
        label: item.label,
        mimeType: item.mimeType,
        extension: item.extension,
        supported,
        hardwareAccelerated,
      };
    })
  );

  // Deduplicate identical labels if one variant is supported
  const seen = new Set<string>();
  return results.filter((r) => {
    const key = `${r.label}_${r.supported}`;
    if (seen.has(key) && !r.supported) return false;
    seen.add(key);
    return true;
  });
}

export function selectRecorderCodec(
  codecs: CodecSupportInfo[],
  preference: CodecPreference
): CodecSupportInfo | null {
  const supported = codecs.filter((c) => c.supported);
  if (supported.length === 0) return null;

  const findByMatch = (predicate: (c: CodecSupportInfo) => boolean) =>
    supported.find(predicate) ?? null;

  if (preference === 'auto_hevc') {
    return (
      findByMatch((c) => c.id.startsWith('hevc')) ??
      findByMatch((c) => c.id.startsWith('h264_mp4')) ??
      findByMatch((c) => c.id === 'vp9_webm') ??
      supported[0]
    );
  }
  if (preference === 'h264') {
    return (
      findByMatch((c) => c.id.includes('h264')) ??
      supported[0]
    );
  }
  if (preference === 'vp9') {
    return findByMatch((c) => c.id === 'vp9_webm') ?? supported[0];
  }
  if (preference === 'av1') {
    return findByMatch((c) => c.id === 'av1_webm') ?? supported[0];
  }
  return supported[0];
}

export async function readStorageQuota(): Promise<StorageQuotaInfo> {
  try {
    if (navigator.storage && typeof navigator.storage.estimate === 'function') {
      const estimate = await navigator.storage.estimate();
      const usage = estimate.usage ?? 0;
      const quota = estimate.quota ?? 0;
      return {
        usageBytes: usage,
        quotaBytes: quota,
        availableBytes: Math.max(0, quota - usage),
        supported: quota > 0,
      };
    }
  } catch {
    // Fallback below
  }
  return {
    usageBytes: 0,
    quotaBytes: 0,
    availableBytes: 0,
    supported: false,
  };
}

export function evaluatePresets(
  measuredHz: number,
  screenWidth: number,
  screenHeight: number,
  bestCodec: CodecSupportInfo | null
): Record<SmartPresetId, PresetEvaluation> {
  const codecPref: CodecPreference = bestCodec?.id.startsWith('hevc') ? 'auto_hevc' : 'h264';
  const maxNativeFps: FpsOption =
    measuredHz >= 115 ? 120 : measuredHz >= 85 ? 90 : measuredHz >= 55 ? 60 : 30;
  const maxPixels = Math.max(screenWidth, screenHeight);

  const smooth: PresetEvaluation = {
    id: 'smooth',
    name: 'Smooth',
    resolution: '720p',
    fps: 60,
    recommendedBitrateMbps: computeRecommendedBitrateMbps('720p', 60, codecPref),
    summary: '720p · 60 FPS · Thermal Friendly',
    supported: measuredHz >= 55,
    advisoryReason:
      measuredHz < 55
        ? `Display refresh rate terukur ${measuredHz} Hz; frame rate aktual akan mengikuti layar.`
        : null,
    fallbackSuggestion: measuredHz < 55 ? 'Gunakan 30 FPS untuk pacing frame yang konsisten.' : null,
  };

  const balanced: PresetEvaluation = {
    id: 'balanced',
    name: 'Balanced',
    resolution: '1080p',
    fps: 60,
    recommendedBitrateMbps: computeRecommendedBitrateMbps('1080p', 60, codecPref),
    summary: '1080p · 60 FPS · Default Studio',
    supported: measuredHz >= 55,
    advisoryReason:
      measuredHz < 55
        ? `Panel terukur ${measuredHz} Hz di bawah 60 Hz; hasil aktual tidak melebihi ${measuredHz} FPS.`
        : null,
    fallbackSuggestion: measuredHz < 55 ? 'Pertimbangkan Smooth 720p atau 30 FPS.' : null,
  };

  const highTargetFps: FpsOption = measuredHz >= 85 ? 90 : 60;
  const highSupported = measuredHz >= 85;
  const high: PresetEvaluation = {
    id: 'high',
    name: 'High',
    resolution: '1080p',
    fps: 90,
    recommendedBitrateMbps: computeRecommendedBitrateMbps('1080p', 90, codecPref),
    summary: highSupported ? '1080p · 90 FPS · High Motion' : '1080p · 90 FPS (Panel 60 Hz)',
    supported: highSupported,
    advisoryReason: highSupported
      ? null
      : `Layar aktif terukur ${measuredHz} Hz. Browser compositor tidak dapat mengirim 90 frame unik per detik.`,
    fallbackSuggestion: highSupported ? null : `Gunakan Balanced 1080p ${highTargetFps} FPS atau aktifkan mode 90/120 Hz di OS.`,
  };

  const ultraSupported = measuredHz >= 115;
  const ultra: PresetEvaluation = {
    id: 'ultra',
    name: 'Ultra',
    resolution: '1080p',
    fps: 120,
    recommendedBitrateMbps: computeRecommendedBitrateMbps('1080p', 120, codecPref),
    summary: ultraSupported ? '1080p · 120 FPS · Pro Capture' : '1080p · 120 FPS (Perlu Panel 120 Hz)',
    supported: ultraSupported,
    advisoryReason: ultraSupported
      ? null
      : `Layar aktif terukur ${measuredHz} Hz. Target 120 FPS hanya efektif pada panel 120 Hz+ dengan beban encoder memadai.`,
    fallbackSuggestion: ultraSupported ? null : `Gunakan Balanced 1080p 60 FPS untuk hasil stabil tanpa frame drop.`,
  };

  const nativeSupported = maxPixels >= 720;
  const native: PresetEvaluation = {
    id: 'native',
    name: 'Native',
    resolution: 'native',
    fps: maxNativeFps,
    recommendedBitrateMbps: computeRecommendedBitrateMbps('native', maxNativeFps, codecPref),
    summary: `${screenWidth}x${screenHeight} · ${maxNativeFps} FPS`,
    supported: nativeSupported,
    advisoryReason: null,
    fallbackSuggestion: null,
  };

  return { smooth, balanced, high, ultra, native };
}

export async function detectDeviceCapabilities(preferHardware = true): Promise<DeviceCapabilities> {
  const screenWidth = typeof window !== 'undefined' ? window.screen.width : 1920;
  const screenHeight = typeof window !== 'undefined' ? window.screen.height : 1080;
  const devicePixelRatio = typeof window !== 'undefined' ? window.devicePixelRatio || 1 : 1;

  const [measuredRefreshHz, codecs, storage] = await Promise.all([
    measureDisplayRefreshRate(28),
    probeSupportedCodecs(preferHardware),
    readStorageQuota(),
  ]);

  const bestCodec = selectRecorderCodec(codecs, 'auto_hevc');
  const displayCaptureSupported = Boolean(
    typeof navigator !== 'undefined' &&
      navigator.mediaDevices &&
      typeof navigator.mediaDevices.getDisplayMedia === 'function'
  );
  const micCaptureSupported = Boolean(
    typeof navigator !== 'undefined' &&
      navigator.mediaDevices &&
      typeof navigator.mediaDevices.getUserMedia === 'function'
  );
  const webCodecsSupported = typeof (window as unknown as { VideoEncoder?: unknown }).VideoEncoder !== 'undefined';
  const documentPipSupported = typeof (window as unknown as { documentPictureInPicture?: unknown }).documentPictureInPicture !== 'undefined';
  const webShareSupported = typeof navigator !== 'undefined' && typeof navigator.share === 'function';

  const presetEvaluations = evaluatePresets(measuredRefreshHz, screenWidth, screenHeight, bestCodec);

  const ua = typeof navigator !== 'undefined' ? navigator.userAgent : '';
  let platformLabel = 'Desktop Browser';
  if (/Android/i.test(ua)) platformLabel = 'Android Web Runtime';
  else if (/iPhone|iPad/i.test(ua)) platformLabel = 'iOS / iPadOS WebKit';
  else if (/Mac/i.test(ua)) platformLabel = 'macOS Chromium / WebKit';
  else if (/Windows/i.test(ua)) platformLabel = 'Windows Desktop Browser';
  else if (/Linux/i.test(ua)) platformLabel = 'Linux Desktop Browser';

  return {
    screenWidth,
    screenHeight,
    devicePixelRatio,
    measuredRefreshHz,
    refreshDetectionComplete: true,
    displayCaptureSupported,
    micCaptureSupported,
    webCodecsSupported,
    documentPipSupported,
    webShareSupported,
    codecs,
    bestCodec,
    storage,
    presetEvaluations,
    platformLabel,
  };
}
