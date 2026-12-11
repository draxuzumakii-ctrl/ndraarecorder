export type AppRoute = 'home' | 'gallery' | 'settings' | 'about';

export type RecorderStatus =
  | 'IDLE'
  | 'REQUESTING_PERMISSION'
  | 'PREPARING'
  | 'RECORDING'
  | 'PAUSED'
  | 'STOPPING'
  | 'FINALIZING'
  | 'COMPLETED'
  | 'ERROR';

export type SmartPresetId = 'smooth' | 'balanced' | 'high' | 'ultra' | 'native';

export type ResolutionOption = '720p' | '1080p' | 'native';

export type FpsOption = 30 | 60 | 90 | 120;

export type CodecPreference = 'auto_hevc' | 'h264' | 'vp9' | 'av1';

export type OrientationPreference = 'auto' | 'landscape' | 'portrait';

export type SampleRateOption = 44100 | 48000;

export type AccentIntensity = 'studio' | 'vivid';

export interface RecorderConfig {
  preset: SmartPresetId;
  resolution: ResolutionOption;
  fps: FpsOption;
  bitrateMbps: number;
  codecPreference: CodecPreference;
  orientation: OrientationPreference;
  internalAudioEnabled: boolean;
  internalAudioGain: number; // 0.0 - 1.5
  micEnabled: boolean;
  micGain: number; // 0.0 - 1.5
  micMuted: boolean;
  sampleRate: SampleRateOption;
  softClipEnabled: boolean;
  overlayEnabled: boolean;
  overlayAutoDim: boolean;
  overlayOpacity: number; // 0.45 - 1.0
  overlayHideDuringCapture: boolean;
  overlayPreferPip: boolean;
  thermalWarningEnabled: boolean;
  preferHardwareEncoder: boolean;
  performanceMonitorEnabled: boolean;
  filePrefix: string;
  storageWarningThresholdMb: number;
  accentIntensity: AccentIntensity;
  hapticFeedback: boolean;
  reducedAnimations: boolean;
  showLiveMonitor: boolean;
}

export interface CodecSupportInfo {
  id: string;
  label: string;
  mimeType: string;
  extension: 'mp4' | 'webm';
  supported: boolean;
  hardwareAccelerated: boolean | null;
}

export interface PresetEvaluation {
  id: SmartPresetId;
  name: string;
  resolution: ResolutionOption;
  fps: FpsOption;
  recommendedBitrateMbps: number;
  summary: string;
  supported: boolean;
  advisoryReason: string | null;
  fallbackSuggestion: string | null;
}

export interface StorageQuotaInfo {
  usageBytes: number;
  quotaBytes: number;
  availableBytes: number;
  supported: boolean;
}

export interface DeviceCapabilities {
  screenWidth: number;
  screenHeight: number;
  devicePixelRatio: number;
  measuredRefreshHz: number;
  refreshDetectionComplete: boolean;
  displayCaptureSupported: boolean;
  micCaptureSupported: boolean;
  webCodecsSupported: boolean;
  documentPipSupported: boolean;
  webShareSupported: boolean;
  codecs: CodecSupportInfo[];
  bestCodec: CodecSupportInfo | null;
  storage: StorageQuotaInfo;
  presetEvaluations: Record<SmartPresetId, PresetEvaluation>;
  platformLabel: string;
}

export interface AudioMeterState {
  internalRmsDb: number; // -60 to 0
  micRmsDb: number; // -60 to 0
  masterPeakDb: number; // -60 to 0
  limiterEngaged: boolean;
  internalTrackActive: boolean;
  micTrackActive: boolean;
}

export interface BookmarkEntry {
  id: string;
  relativeMs: number;
  wallClockIso: string;
  label: string;
}

export interface PerformanceSnapshot {
  targetFps: number;
  actualFps: number;
  droppedFrames: number;
  totalFrames: number;
  droppedRatioPercent: number;
  encodingStatus: string;
  thermalAlertActive: boolean;
  thermalMessage: string | null;
}

export interface RecordingEntry {
  id: string;
  filename: string;
  blob: Blob;
  thumbnailDataUrl: string | null;
  mimeType: string;
  extension: 'mp4' | 'webm';
  codecLabel: string;
  width: number;
  height: number;
  targetFps: number;
  actualAvgFps: number;
  droppedFrames: number;
  bitrateBps: number;
  durationMs: number;
  sizeBytes: number;
  hasInternalAudio: boolean;
  hasMicAudio: boolean;
  sampleRate: number;
  createdAt: string;
  bookmarks: BookmarkEntry[];
}

export interface PendingRecoverySession {
  sessionId: string;
  filename: string;
  mimeType: string;
  extension: 'mp4' | 'webm';
  codecLabel: string;
  width: number;
  height: number;
  targetFps: number;
  bitrateBps: number;
  startedAt: string;
  lastUpdatedAt: string;
  chunkCount: number;
  totalBytes: number;
  hasInternalAudio: boolean;
  hasMicAudio: boolean;
  sampleRate: number;
  bookmarks: BookmarkEntry[];
}

export interface AppErrorInfo {
  code: string;
  title: string;
  message: string;
  technicalDetail: string;
  recoveryAction: string;
}
