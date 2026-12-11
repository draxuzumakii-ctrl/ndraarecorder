import {
  CodecPreference,
  FpsOption,
  RecorderConfig,
  ResolutionOption,
  SmartPresetId,
} from '../types/recorder';

const CONFIG_STORAGE_KEY = 'ndrarecorder_config_v1';

export const DEFAULT_CONFIG: RecorderConfig = {
  preset: 'balanced',
  resolution: '1080p',
  fps: 60,
  bitrateMbps: 16,
  codecPreference: 'auto_hevc',
  orientation: 'auto',
  internalAudioEnabled: true,
  internalAudioGain: 1.0,
  micEnabled: true,
  micGain: 0.9,
  micMuted: false,
  sampleRate: 48000,
  softClipEnabled: true,
  overlayEnabled: true,
  overlayAutoDim: true,
  overlayOpacity: 0.92,
  overlayHideDuringCapture: false,
  overlayPreferPip: false,
  thermalWarningEnabled: true,
  preferHardwareEncoder: true,
  performanceMonitorEnabled: true,
  filePrefix: 'NDRARECORDER',
  storageWarningThresholdMb: 512,
  accentIntensity: 'studio',
  hapticFeedback: true,
  reducedAnimations: false,
  showLiveMonitor: true,
};

export function loadSavedConfig(): RecorderConfig {
  try {
    const raw = localStorage.getItem(CONFIG_STORAGE_KEY);
    if (!raw) return DEFAULT_CONFIG;
    const parsed = JSON.parse(raw) as Partial<RecorderConfig>;
    return {
      ...DEFAULT_CONFIG,
      ...parsed,
      bitrateMbps: clampNumber(parsed.bitrateMbps ?? DEFAULT_CONFIG.bitrateMbps, 8, 30),
      internalAudioGain: clampNumber(
        parsed.internalAudioGain ?? DEFAULT_CONFIG.internalAudioGain,
        0,
        1.5
      ),
      micGain: clampNumber(parsed.micGain ?? DEFAULT_CONFIG.micGain, 0, 1.5),
      overlayOpacity: clampNumber(
        parsed.overlayOpacity ?? DEFAULT_CONFIG.overlayOpacity,
        0.45,
        1.0
      ),
      storageWarningThresholdMb: clampNumber(
        parsed.storageWarningThresholdMb ?? DEFAULT_CONFIG.storageWarningThresholdMb,
        128,
        4096
      ),
    };
  } catch {
    return DEFAULT_CONFIG;
  }
}

export function saveConfig(config: RecorderConfig): void {
  try {
    localStorage.setItem(CONFIG_STORAGE_KEY, JSON.stringify(config));
  } catch {
    // Ignore storage quota issues for small preferences
  }
}

export function clampNumber(value: number, min: number, max: number): number {
  if (!Number.isFinite(value)) return min;
  return Math.min(max, Math.max(min, value));
}

export function computeRecommendedBitrateMbps(
  resolution: ResolutionOption,
  fps: FpsOption,
  codec: CodecPreference
): number {
  let base = 12;
  if (resolution === '720p') {
    base = fps >= 90 ? 14 : fps >= 60 ? 10 : 8;
  } else if (resolution === '1080p') {
    base = fps >= 120 ? 26 : fps >= 90 ? 22 : fps >= 60 ? 16 : 12;
  } else {
    base = fps >= 120 ? 30 : fps >= 90 ? 26 : fps >= 60 ? 22 : 16;
  }

  // HEVC / VP9 / AV1 achieve higher efficiency at slightly lower bitrate
  if (codec === 'auto_hevc' || codec === 'vp9' || codec === 'av1') {
    base = Math.max(8, Math.round(base * 0.85));
  }
  return clampNumber(base, 8, 30);
}

export function resolveTargetDimensions(
  resolution: ResolutionOption,
  orientation: 'auto' | 'landscape' | 'portrait',
  screenWidth: number,
  screenHeight: number,
  dpr: number
): { width: number; height: number } {
  const rawW = Math.round(screenWidth * Math.min(dpr, 2));
  const rawH = Math.round(screenHeight * Math.min(dpr, 2));
  const isSourceLandscape = rawW >= rawH;

  let targetLandscape = isSourceLandscape;
  if (orientation === 'landscape') targetLandscape = true;
  if (orientation === 'portrait') targetLandscape = false;

  if (resolution === '720p') {
    return targetLandscape ? { width: 1280, height: 720 } : { width: 720, height: 1280 };
  }
  if (resolution === '1080p') {
    return targetLandscape ? { width: 1920, height: 1080 } : { width: 1080, height: 1920 };
  }

  // Native clamped to multiples of 2 for codec compatibility
  const w = Math.max(640, rawW - (rawW % 2));
  const h = Math.max(480, rawH - (rawH % 2));
  if (orientation === 'landscape' && h > w) return { width: h, height: w };
  if (orientation === 'portrait' && w > h) return { width: h, height: w };
  return { width: w, height: h };
}

export function getPresetTargetSpec(preset: SmartPresetId): {
  resolution: ResolutionOption;
  fps: FpsOption;
  label: string;
} {
  switch (preset) {
    case 'smooth':
      return { resolution: '720p', fps: 60, label: 'Smooth' };
    case 'balanced':
      return { resolution: '1080p', fps: 60, label: 'Balanced' };
    case 'high':
      return { resolution: '1080p', fps: 90, label: 'High' };
    case 'ultra':
      return { resolution: '1080p', fps: 120, label: 'Ultra' };
    case 'native':
      return { resolution: 'native', fps: 60, label: 'Native' };
  }
}

export function formatDurationMs(ms: number): string {
  const totalSeconds = Math.max(0, Math.floor(ms / 1000));
  const hours = Math.floor(totalSeconds / 3600);
  const minutes = Math.floor((totalSeconds % 3600) / 60);
  const seconds = totalSeconds % 60;
  const pad = (n: number) => String(n).padStart(2, '0');
  if (hours > 0) {
    return `${pad(hours)}:${pad(minutes)}:${pad(seconds)}`;
  }
  return `${pad(minutes)}:${pad(seconds)}`;
}

export function formatBytes(bytes: number): string {
  if (!Number.isFinite(bytes) || bytes <= 0) return '0 B';
  const units = ['B', 'KB', 'MB', 'GB'];
  let idx = 0;
  let val = bytes;
  while (val >= 1024 && idx < units.length - 1) {
    val /= 1024;
    idx++;
  }
  return `${val.toFixed(idx === 0 ? 0 : val >= 100 ? 0 : 1)} ${units[idx]}`;
}

export function buildRecordingFilename(prefix: string, ext: 'mp4' | 'webm', date = new Date()): string {
  const cleanPrefix = prefix.replace(/[^a-zA-Z0-9_-]/g, '') || 'NDRARECORDER';
  const pad = (n: number) => String(n).padStart(2, '0');
  const y = date.getFullYear();
  const m = pad(date.getMonth() + 1);
  const d = pad(date.getDate());
  const hh = pad(date.getHours());
  const mm = pad(date.getMinutes());
  const ss = pad(date.getSeconds());
  return `${cleanPrefix}_${y}-${m}-${d}_${hh}-${mm}-${ss}.${ext}`;
}
