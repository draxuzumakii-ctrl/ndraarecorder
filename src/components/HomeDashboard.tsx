import React, { useEffect, useRef } from 'react';
import {
  AlertTriangle,
  Bookmark,
  Circle,
  Eye,
  HardDrive,
  Mic,
  MicOff,
  Monitor,
  Pause,
  Play,
  RefreshCw,
  Settings,
  ShieldCheck,
  Sliders,
  Square,
  Volume2,
  VolumeX,
} from 'lucide-react';
import {
  computeRecommendedBitrateMbps,
  formatBytes,
  formatDurationMs,
} from '../engine/configDefaults';
import {
  AppErrorInfo,
  AudioMeterState,
  BookmarkEntry,
  CodecPreference,
  DeviceCapabilities,
  FpsOption,
  PendingRecoverySession,
  PerformanceSnapshot,
  RecorderConfig,
  RecorderStatus,
  ResolutionOption,
  SmartPresetId,
} from '../types/recorder';
import {
  DbMeterBar,
  SegmentedControl,
  SoftInset,
  SoftSurface,
  SoftToggle,
} from './NeuPrimitives';

interface HomeDashboardProps {
  config: RecorderConfig;
  status: RecorderStatus;
  capabilities: DeviceCapabilities | null;
  elapsedMs: number;
  bookmarks: BookmarkEntry[];
  audioMeter: AudioMeterState;
  isMicTesting: boolean;
  previewStream: MediaStream | null;
  performance: PerformanceSnapshot;
  recoverySessions: PendingRecoverySession[];
  activeError: AppErrorInfo | null;
  noticeMessage: string | null;
  overlayHiddenByUser: boolean;
  onStartRecording: () => void;
  onStopRecording: () => void;
  onPauseRecording: () => void;
  onResumeRecording: () => void;
  onAddBookmark: () => void;
  onToggleMicTest: () => void;
  onUpdateConfig: (patch: Partial<RecorderConfig>) => void;
  onApplyPreset: (preset: SmartPresetId) => void;
  onApplyThermalStepDown: () => void;
  onDismissThermalAlert: () => void;
  onRecoverSession: (session: PendingRecoverySession) => void;
  onDiscardRecovery: (sessionId: string) => void;
  onClearError: () => void;
  onClearNotice: () => void;
  onRestoreOverlay: () => void;
  onOpenSettings: () => void;
}

export const HomeDashboard: React.FC<HomeDashboardProps> = ({
  config,
  status,
  capabilities,
  elapsedMs,
  bookmarks,
  audioMeter,
  isMicTesting,
  previewStream,
  performance,
  recoverySessions,
  activeError,
  noticeMessage,
  overlayHiddenByUser,
  onStartRecording,
  onStopRecording,
  onPauseRecording,
  onResumeRecording,
  onAddBookmark,
  onToggleMicTest,
  onUpdateConfig,
  onApplyPreset,
  onApplyThermalStepDown,
  onDismissThermalAlert,
  onRecoverSession,
  onDiscardRecovery,
  onClearError,
  onClearNotice,
  onRestoreOverlay,
  onOpenSettings,
}) => {
  const previewVideoRef = useRef<HTMLVideoElement | null>(null);
  const isRecordingOrPaused = status === 'RECORDING' || status === 'PAUSED';
  const isBusy =
    status === 'REQUESTING_PERMISSION' ||
    status === 'PREPARING' ||
    status === 'STOPPING' ||
    status === 'FINALIZING';
  const settingsLocked = isRecordingOrPaused || isBusy;

  useEffect(() => {
    const videoEl = previewVideoRef.current;
    if (!videoEl) return;
    if (previewStream && config.showLiveMonitor) {
      videoEl.srcObject = previewStream;
      void videoEl.play().catch(() => {});
    } else {
      videoEl.srcObject = null;
    }
  }, [previewStream, config.showLiveMonitor]);

  const recommendedBitrate = computeRecommendedBitrateMbps(
    config.resolution,
    config.fps,
    config.codecPreference
  );

  const activePresetEval = capabilities?.presetEvaluations[config.preset] ?? null;

  // Estimate remaining recording minutes from available storage quota & current bitrate
  const bytesPerMinute = ((config.bitrateMbps * 1_000_000) / 8) * 60;
  const availableBytes = capabilities?.storage.availableBytes ?? 0;
  const estimatedMinutes =
    capabilities?.storage.supported && bytesPerMinute > 0
      ? Math.floor(availableBytes / bytesPerMinute)
      : null;

  const isLowStorage =
    Boolean(capabilities?.storage.supported) &&
    availableBytes < config.storageWarningThresholdMb * 1024 * 1024;

  const statusLabel = (() => {
    switch (status) {
      case 'IDLE':
      case 'COMPLETED':
        return 'READY';
      case 'REQUESTING_PERMISSION':
        return 'AWAITING PERMISSION';
      case 'PREPARING':
        return 'PREPARING PIPELINE';
      case 'RECORDING':
        return 'RECORDING';
      case 'PAUSED':
        return 'PAUSED';
      case 'STOPPING':
        return 'STOPPING';
      case 'FINALIZING':
        return 'FINALIZING FILE';
      case 'ERROR':
        return 'RECOVERY NEEDED';
    }
  })();

  const primaryPresets: SmartPresetId[] = ['smooth', 'balanced', 'high', 'ultra', 'native'];

  return (
    <div className="space-y-6">
      {/* Top Studio Header */}
      <header className="flex flex-wrap items-center justify-between gap-4">
        <div className="flex items-center gap-3.5">
          <div className="neu-raised-sm flex h-11 w-11 shrink-0 items-center justify-center rounded-xl">
            <svg
              viewBox="0 0 28 28"
              className="h-6 w-6"
              fill="none"
              aria-hidden="true"
            >
              <rect
                x="3"
                y="5"
                width="22"
                height="18"
                rx="4.5"
                stroke="#F1F3F5"
                strokeWidth="2"
              />
              <circle cx="14" cy="14" r="4.2" fill="#E53935" />
            </svg>
          </div>
          <div>
            <h1 className="font-display text-xl font-bold tracking-tight text-[#F1F3F5] sm:text-2xl">
              NDRARECORDER
            </h1>
            <p className="text-xs text-[#9AA1AA] sm:text-sm">
              {capabilities
                ? `${capabilities.screenWidth}x${capabilities.screenHeight} · ${capabilities.measuredRefreshHz} Hz · ${
                    capabilities.bestCodec?.label ?? 'WebM Encoder'
                  }`
                : 'Memeriksa kapabilitas hardware dan codec...'}
            </p>
          </div>
        </div>

        <div className="flex items-center gap-3">
          {isRecordingOrPaused && config.overlayEnabled && overlayHiddenByUser ? (
            <button
              type="button"
              onClick={onRestoreOverlay}
              className="neu-raised-sm flex min-h-[44px] items-center gap-2 rounded-xl px-3.5 py-2 text-xs font-medium text-[#F1F3F5] whitespace-nowrap shrink-0 hover:text-[#FF4D4D] cursor-pointer"
            >
              <Eye className="h-4 w-4" />
              Tampilkan Pill
            </button>
          ) : null}

          <button
            type="button"
            onClick={onOpenSettings}
            className="neu-raised-sm flex min-h-[44px] items-center gap-2 rounded-xl px-4 py-2 text-xs font-medium text-[#CBD2D9] whitespace-nowrap shrink-0 hover:text-[#F1F3F5] cursor-pointer"
          >
            <Settings className="h-4 w-4" />
            Settings
          </button>
        </div>
      </header>

      {/* Crash Recovery Banner */}
      {recoverySessions.length > 0 ? (
        <SoftSurface className="border border-[#F59E0B]/30">
          <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
            <div className="space-y-1">
              <div className="flex items-center gap-2 text-sm font-semibold text-[#F59E0B]">
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>Ditemukan {recoverySessions.length} sesi rekaman belum difinalisasi</span>
              </div>
              <p className="text-xs text-[#CBD2D9]">
                {recoverySessions[0].filename} · {formatBytes(recoverySessions[0].totalBytes)} ·{' '}
                {recoverySessions[0].chunkCount} segmen tersimpan
              </p>
            </div>
            <div className="flex flex-wrap items-center gap-2.5">
              <button
                type="button"
                onClick={() => void onRecoverSession(recoverySessions[0])}
                className="min-h-[44px] rounded-xl bg-[#E53935] px-4 py-2 text-xs font-semibold text-white whitespace-nowrap shrink-0 hover:bg-[#FF4D4D] cursor-pointer"
              >
                Pulihkan ke Gallery
              </button>
              <button
                type="button"
                onClick={() => void onDiscardRecovery(recoverySessions[0].sessionId)}
                className="neu-raised-sm min-h-[44px] rounded-xl px-4 py-2 text-xs font-medium text-[#CBD2D9] whitespace-nowrap shrink-0 hover:text-white cursor-pointer"
              >
                Buang Sesi
              </button>
            </div>
          </div>
        </SoftSurface>
      ) : null}

      {/* Structured Error Card */}
      {activeError ? (
        <SoftSurface className="border border-[#E53935]/40">
          <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-start">
            <div className="space-y-1.5">
              <div className="flex items-center gap-2 text-sm font-semibold text-[#FF4D4D]">
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>
                  {activeError.title} ({activeError.code})
                </span>
              </div>
              <p className="text-sm text-[#F1F3F5]">{activeError.message}</p>
              <p className="text-xs text-[#9AA1AA]">Saran: {activeError.recoveryAction}</p>
              <p className="font-mono-tabular text-[11px] text-[#7C848E]">
                Detail teknis: {activeError.technicalDetail}
              </p>
            </div>
            <button
              type="button"
              onClick={onClearError}
              className="neu-raised-sm min-h-[40px] rounded-xl px-3.5 py-2 text-xs font-medium text-[#F1F3F5] whitespace-nowrap shrink-0 cursor-pointer"
            >
              Tutup
            </button>
          </div>
        </SoftSurface>
      ) : null}

      {/* Notice Banner */}
      {noticeMessage ? (
        <div className="neu-inset flex items-center justify-between gap-4 rounded-xl px-4 py-3 text-xs text-[#CBD2D9]">
          <span>{noticeMessage}</span>
          <button
            type="button"
            onClick={onClearNotice}
            className="min-h-[36px] px-2 text-xs font-medium text-[#F1F3F5] hover:text-[#FF4D4D] whitespace-nowrap shrink-0 cursor-pointer"
          >
            Tutup
          </button>
        </div>
      ) : null}

      {/* Thermal / Frame-Drop Protection Alert */}
      {performance.thermalAlertActive && performance.thermalMessage ? (
        <SoftSurface className="border border-[#F59E0B]/40">
          <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
            <div className="space-y-1">
              <div className="flex items-center gap-2 text-sm font-semibold text-[#F59E0B]">
                <AlertTriangle className="h-4 w-4 shrink-0" />
                <span>Peringatan Beban Encoder / Thermal</span>
              </div>
              <p className="text-xs text-[#CBD2D9]">{performance.thermalMessage}</p>
            </div>
            <div className="flex items-center gap-2.5">
              <button
                type="button"
                onClick={onApplyThermalStepDown}
                className="min-h-[44px] rounded-xl bg-[#F59E0B] px-4 py-2 text-xs font-semibold text-[#181B1E] whitespace-nowrap shrink-0 cursor-pointer"
              >
                Turunkan Preset Berikutnya
              </button>
              <button
                type="button"
                onClick={onDismissThermalAlert}
                className="neu-raised-sm min-h-[44px] rounded-xl px-3.5 py-2 text-xs font-medium text-[#CBD2D9] whitespace-nowrap shrink-0 cursor-pointer"
              >
                Abaikan
              </button>
            </div>
          </div>
        </SoftSurface>
      ) : null}

      {/* Main Recording Centerpiece (Focal Anchor) */}
      <SoftSurface>
        <div className="grid gap-6 lg:grid-cols-12 lg:items-center">
          {/* Left: Primary Record Control & Timer */}
          <div className="flex flex-col items-center justify-center gap-5 text-center lg:col-span-5">
            <div className="flex items-center gap-2.5 text-xs font-semibold tracking-wider text-[#CBD2D9]">
              <span
                className={`h-2.5 w-2.5 rounded-full ${
                  status === 'RECORDING'
                    ? 'bg-[#FF4D4D] shadow-[0_0_10px_rgba(255,77,77,0.85)]'
                    : status === 'PAUSED'
                      ? 'bg-[#F59E0B]'
                      : 'bg-[#10B981]'
                }`}
              />
              <span>{statusLabel}</span>
            </div>

            {/* Tactile Crimson Ember Record / Stop Trigger */}
            {!isRecordingOrPaused ? (
              <button
                type="button"
                disabled={isBusy}
                onClick={onStartRecording}
                aria-label="Start Screen Recording"
                className={`group relative flex h-36 w-36 items-center justify-center rounded-full neu-inset p-3 transition-transform duration-150 focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-[#FF4D4D] ${
                  isBusy ? 'cursor-wait opacity-70' : 'cursor-pointer active:scale-[0.97]'
                }`}
              >
                <span className="flex h-full w-full flex-col items-center justify-center gap-1.5 rounded-full bg-gradient-to-br from-[#FF4D4D] via-[#E53935] to-[#B71C1C] text-white neu-ember-glow transition-transform duration-150 group-hover:scale-[1.03]">
                  <Circle className="h-7 w-7 fill-current" />
                  <span className="font-display text-xs font-bold tracking-wider">
                    {isBusy ? 'MEMUAT' : 'RECORD'}
                  </span>
                </span>
              </button>
            ) : (
              <div className="flex flex-col items-center gap-4">
                <div className="font-mono-tabular text-4xl font-bold tracking-tight text-[#F1F3F5] sm:text-5xl">
                  {formatDurationMs(elapsedMs)}
                </div>

                <div className="flex flex-wrap items-center justify-center gap-3">
                  <button
                    type="button"
                    onClick={status === 'PAUSED' ? onResumeRecording : onPauseRecording}
                    className="neu-raised-sm flex min-h-[48px] items-center gap-2 rounded-xl px-4 py-2.5 text-sm font-medium text-[#F1F3F5] hover:text-[#FF4D4D] whitespace-nowrap shrink-0 cursor-pointer"
                  >
                    {status === 'PAUSED' ? (
                      <>
                        <Play className="h-4 w-4 fill-current" />
                        Resume
                      </>
                    ) : (
                      <>
                        <Pause className="h-4 w-4" />
                        Pause
                      </>
                    )}
                  </button>

                  <button
                    type="button"
                    onClick={onAddBookmark}
                    className="neu-raised-sm flex min-h-[48px] items-center gap-2 rounded-xl px-4 py-2.5 text-sm font-medium text-[#F1F3F5] hover:text-[#FF4D4D] whitespace-nowrap shrink-0 cursor-pointer"
                  >
                    <Bookmark className="h-4 w-4" />
                    Bookmark ({bookmarks.length})
                  </button>

                  <button
                    type="button"
                    onClick={onStopRecording}
                    className="flex min-h-[48px] items-center gap-2 rounded-xl bg-gradient-to-br from-[#FF4D4D] to-[#C62828] px-5 py-2.5 text-sm font-semibold text-white neu-ember-glow whitespace-nowrap shrink-0 active:scale-[0.98] cursor-pointer"
                  >
                    <Square className="h-4 w-4 fill-current" />
                    Stop
                  </button>
                </div>
              </div>
            )}

            {/* Unboxed Config Readout (Zero-Pill Discipline) */}
            <div className="font-mono-tabular text-xs text-[#9AA1AA]">
              {config.resolution === 'native' ? 'Native' : config.resolution} ·{' '}
              {config.fps} FPS Target · {config.bitrateMbps} Mbps ·{' '}
              {config.internalAudioEnabled ? 'Internal' : 'No Internal'}
              {config.micEnabled
                ? config.micMuted
                  ? ' · Mic Muted'
                  : ' · Mic On'
                : ''}
            </div>
          </div>

          {/* Right: Live Telemetry & Optional Capture Monitor */}
          <div className="space-y-4 lg:col-span-7">
            <div className="grid grid-cols-2 gap-3 sm:grid-cols-4">
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Target FPS</div>
                <div className="font-mono-tabular mt-1 text-lg font-bold text-[#F1F3F5]">
                  {config.fps} FPS
                </div>
              </SoftInset>
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Actual FPS</div>
                <div className="font-mono-tabular mt-1 text-lg font-bold text-[#F1F3F5]">
                  {isRecordingOrPaused
                    ? performance.actualFps > 0
                      ? `${performance.actualFps} FPS`
                      : 'Measuring...'
                    : '-- FPS'}
                </div>
              </SoftInset>
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Dropped Frames</div>
                <div className="font-mono-tabular mt-1 text-lg font-bold text-[#F1F3F5]">
                  {isRecordingOrPaused ? performance.droppedFrames : 0}
                </div>
              </SoftInset>
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Encoder Status</div>
                <div className="mt-1 truncate text-sm font-semibold text-[#CBD2D9]">
                  {performance.encodingStatus}
                </div>
              </SoftInset>
            </div>

            {previewStream && config.showLiveMonitor ? (
              <div className="neu-inset overflow-hidden rounded-xl">
                <div className="flex items-center justify-between border-b border-white/[0.06] px-3.5 py-2 text-xs text-[#9AA1AA]">
                  <span className="flex items-center gap-2">
                    <Monitor className="h-3.5 w-3.5 text-[#FF4D4D]" />
                    Live Capture Monitor
                  </span>
                  <button
                    type="button"
                    onClick={() => onUpdateConfig({ showLiveMonitor: false })}
                    className="text-xs text-[#CBD2D9] hover:text-white cursor-pointer"
                  >
                    Matikan Preview
                  </button>
                </div>
                <video
                  ref={previewVideoRef}
                  muted
                  playsInline
                  className="aspect-video w-full bg-[#171A1D] object-contain"
                />
              </div>
            ) : (
              <SoftInset className="flex flex-col justify-between gap-3 sm:flex-row sm:items-center">
                <div className="space-y-0.5">
                  <div className="text-xs font-semibold text-[#F1F3F5]">
                    Low-Overhead Capture Pipeline
                  </div>
                  <div className="text-xs text-[#9AA1AA]">
                    {previewStream
                      ? 'Live preview dimatikan selama sesi aktif untuk menjaga frame pacing.'
                      : 'Stream display & mixer audio akan diinisialisasi saat tombol Record ditekan.'}
                  </div>
                </div>
                {previewStream ? (
                  <button
                    type="button"
                    onClick={() => onUpdateConfig({ showLiveMonitor: true })}
                    className="neu-raised-sm min-h-[40px] rounded-xl px-3 py-1.5 text-xs font-medium text-[#CBD2D9] whitespace-nowrap shrink-0 cursor-pointer"
                  >
                    Aktifkan Preview
                  </button>
                ) : null}
              </SoftInset>
            )}
          </div>
        </div>
      </SoftSurface>

      {/* Smart Presets Strip (Smooth, Balanced, High, Ultra, Native) */}
      <SoftSurface>
        <div className="mb-4 flex flex-wrap items-center justify-between gap-3">
          <div>
            <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
              Smart Device Presets
            </h2>
            <p className="text-xs text-[#9AA1AA]">
              Evaluasi otomatis berdasarkan refresh rate layar dan encoder browser Anda.
            </p>
          </div>
          {capabilities ? (
            <span className="font-mono-tabular text-xs text-[#9AA1AA]">
              Panel terukur {capabilities.measuredRefreshHz} Hz
            </span>
          ) : null}
        </div>

        <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
          {primaryPresets.map((id) => {
            const evalItem = capabilities?.presetEvaluations[id];
            const isSelected = config.preset === id;
            const title = evalItem?.name ?? id.toUpperCase();
            const sub =
              evalItem?.summary ??
              (id === 'smooth'
                ? '720p · 60 FPS'
                : id === 'balanced'
                  ? '1080p · 60 FPS'
                  : id === 'high'
                    ? '1080p · 90 FPS'
                    : id === 'ultra'
                      ? '1080p · 120 FPS'
                      : 'Native Display');

            return (
              <button
                key={id}
                type="button"
                disabled={settingsLocked}
                onClick={() => onApplyPreset(id)}
                className={`flex min-h-[82px] flex-col justify-between rounded-xl p-3.5 text-left transition-all duration-150 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FF4D4D] ${
                  isSelected
                    ? 'neu-inset ring-1 ring-[#E53935]/70'
                    : 'neu-raised-sm hover:brightness-105'
                } ${settingsLocked ? 'cursor-not-allowed opacity-60' : 'cursor-pointer'}`}
              >
                <div className="flex items-center justify-between gap-2">
                  <span className="font-display text-sm font-semibold text-[#F1F3F5]">
                    {title}
                  </span>
                  {evalItem && !evalItem.supported ? (
                    <span className="text-[11px] font-medium text-[#F59E0B]">Terbatas</span>
                  ) : isSelected ? (
                    <span className="text-[11px] font-semibold text-[#FF4D4D]">Aktif</span>
                  ) : null}
                </div>
                <div className="font-mono-tabular mt-2 text-xs text-[#9AA1AA]">{sub}</div>
              </button>
            );
          })}
        </div>

        {activePresetEval && activePresetEval.advisoryReason ? (
          <div className="mt-4 neu-inset rounded-xl px-4 py-3 text-xs text-[#F59E0B]">
            <div className="font-semibold">{activePresetEval.advisoryReason}</div>
            {activePresetEval.fallbackSuggestion ? (
              <div className="mt-1 text-[#CBD2D9]">
                Rekomendasi: {activePresetEval.fallbackSuggestion}
              </div>
            ) : null}
          </div>
        ) : null}
      </SoftSurface>

      {/* Two-Column Deck: Recording Config & Audio DSP Mixer */}
      <div className="grid gap-6 lg:grid-cols-2">
        {/* Video Encoder Configuration */}
        <SoftSurface className="space-y-5">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-2.5">
              <Sliders className="h-4 w-4 text-[#FF4D4D]" />
              <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
                Konfigurasi Video
              </h2>
            </div>
            <span className="font-mono-tabular text-xs text-[#9AA1AA]">
              Rekomendasi {recommendedBitrate} Mbps
            </span>
          </div>

          <div className="space-y-2">
            <label className="block text-xs font-medium text-[#CBD2D9]">Resolusi Target</label>
            <SegmentedControl<ResolutionOption>
              ariaLabel="Resolusi Target"
              disabled={settingsLocked}
              value={config.resolution}
              onChange={(resolution) =>
                onUpdateConfig({
                  resolution,
                  bitrateMbps: computeRecommendedBitrateMbps(
                    resolution,
                    config.fps,
                    config.codecPreference
                  ),
                })
              }
              options={[
                { value: '720p', label: '720p' },
                { value: '1080p', label: '1080p' },
                { value: 'native', label: 'Native' },
              ]}
            />
          </div>

          <div className="space-y-2">
            <label className="block text-xs font-medium text-[#CBD2D9]">Frame Rate Target</label>
            <SegmentedControl<FpsOption>
              ariaLabel="Frame Rate Target"
              disabled={settingsLocked}
              value={config.fps}
              onChange={(fps) =>
                onUpdateConfig({
                  fps,
                  bitrateMbps: computeRecommendedBitrateMbps(
                    config.resolution,
                    fps,
                    config.codecPreference
                  ),
                })
              }
              options={[
                { value: 30, label: '30 FPS' },
                { value: 60, label: '60 FPS' },
                { value: 90, label: '90 FPS' },
                { value: 120, label: '120 FPS' },
              ]}
            />
          </div>

          <div className="space-y-2">
            <label className="block text-xs font-medium text-[#CBD2D9]">Prioritas Codec</label>
            <SegmentedControl<CodecPreference>
              ariaLabel="Prioritas Codec"
              disabled={settingsLocked}
              value={config.codecPreference}
              onChange={(codecPreference) => onUpdateConfig({ codecPreference })}
              options={[
                { value: 'auto_hevc', label: 'HEVC / Auto' },
                { value: 'h264', label: 'H.264' },
                { value: 'vp9', label: 'VP9' },
                { value: 'av1', label: 'AV1' },
              ]}
            />
          </div>

          <div className="space-y-2.5">
            <div className="flex items-center justify-between text-xs">
              <label htmlFor="home-bitrate-slider" className="font-medium text-[#CBD2D9]">
                Video Bitrate
              </label>
              <span className="font-mono-tabular font-semibold text-[#F1F3F5]">
                {config.bitrateMbps} Mbps
              </span>
            </div>
            <input
              id="home-bitrate-slider"
              type="range"
              min={8}
              max={30}
              step={1}
              disabled={settingsLocked}
              value={config.bitrateMbps}
              onChange={(e) => onUpdateConfig({ bitrateMbps: Number(e.target.value) })}
              className="neu-range w-full"
            />
            <div className="font-mono-tabular flex justify-between text-[11px] text-[#7C848E]">
              <span>8 Mbps</span>
              <span>16 Mbps</span>
              <span>30 Mbps</span>
            </div>
          </div>
        </SoftSurface>

        {/* Dual-Source Audio DSP Mixer + Soft-Clipping Limiter */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center justify-between gap-3">
            <div className="flex items-center gap-2.5">
              <Volume2 className="h-4 w-4 text-[#FF4D4D]" />
              <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
                Audio DSP Mixer
              </h2>
            </div>

            {!isRecordingOrPaused ? (
              <button
                type="button"
                onClick={() => void onToggleMicTest()}
                className={`neu-raised-sm min-h-[40px] rounded-xl px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 cursor-pointer ${
                  isMicTesting ? 'text-[#FF4D4D]' : 'text-[#CBD2D9]'
                }`}
              >
                {isMicTesting ? 'Hentikan Uji Mic' : 'Uji Level Mic'}
              </button>
            ) : (
              <button
                type="button"
                disabled={!config.micEnabled}
                onClick={() => onUpdateConfig({ micMuted: !config.micMuted })}
                className={`neu-raised-sm flex min-h-[40px] items-center gap-1.5 rounded-xl px-3 py-1.5 text-xs font-medium whitespace-nowrap shrink-0 cursor-pointer ${
                  config.micMuted ? 'text-[#FF4D4D]' : 'text-[#10B981]'
                }`}
              >
                {config.micMuted ? (
                  <>
                    <MicOff className="h-3.5 w-3.5" />
                    Mic Muted
                  </>
                ) : (
                  <>
                    <Mic className="h-3.5 w-3.5" />
                    Mic Live
                  </>
                )}
              </button>
            )}
          </div>

          <div className="space-y-2">
            <SoftToggle
              label="Internal Audio (System / Tab)"
              description="Menangkap audio aplikasi atau tab sesuai izin kebijakan browser."
              checked={config.internalAudioEnabled}
              disabled={settingsLocked}
              onChange={(internalAudioEnabled) => onUpdateConfig({ internalAudioEnabled })}
            />
            <div className="px-3">
              <div className="mb-1 flex justify-between text-xs text-[#9AA1AA]">
                <span>Gain Internal</span>
                <span className="font-mono-tabular">
                  {Math.round(config.internalAudioGain * 100)}%
                </span>
              </div>
              <input
                type="range"
                min={0}
                max={1.5}
                step={0.05}
                disabled={!config.internalAudioEnabled}
                value={config.internalAudioGain}
                onChange={(e) => onUpdateConfig({ internalAudioGain: Number(e.target.value) })}
                className="neu-range w-full"
              />
            </div>
          </div>

          <div className="space-y-2">
            <SoftToggle
              label="Microphone"
              description={`Sample rate ${config.sampleRate === 48000 ? '48 kHz' : '44.1 kHz'} · AAC / Opus mix`}
              checked={config.micEnabled}
              disabled={settingsLocked}
              onChange={(micEnabled) => onUpdateConfig({ micEnabled })}
            />
            <div className="px-3">
              <div className="mb-1 flex justify-between text-xs text-[#9AA1AA]">
                <span>Gain Mikrofon</span>
                <span className="font-mono-tabular">{Math.round(config.micGain * 100)}%</span>
              </div>
              <input
                type="range"
                min={0}
                max={1.5}
                step={0.05}
                disabled={!config.micEnabled}
                value={config.micGain}
                onChange={(e) => onUpdateConfig({ micGain: Number(e.target.value) })}
                className="neu-range w-full"
              />
            </div>
          </div>

          <SoftToggle
            label="Soft-Clipping Limiter"
            description={
              audioMeter.limiterEngaged
                ? 'Limiter aktif menahan puncak sinyal gabungan agar bebas distorsi.'
                : 'Kurva saturasi tanh + safety ceiling -1.5 dBFS mencegah clipping.'
            }
            checked={config.softClipEnabled}
            onChange={(softClipEnabled) => onUpdateConfig({ softClipEnabled })}
          />

          {/* Live dBFS Meters */}
          <SoftInset className="space-y-3">
            <div className="flex items-center justify-between text-xs">
              <span className="flex items-center gap-1.5 font-medium text-[#CBD2D9]">
                {config.internalAudioEnabled || config.micEnabled ? (
                  <ShieldCheck className="h-3.5 w-3.5 text-[#10B981]" />
                ) : (
                  <VolumeX className="h-3.5 w-3.5 text-[#7C848E]" />
                )}
                Master Bus & Channel Meters
              </span>
              <span
                className={`text-[11px] font-medium ${
                  audioMeter.limiterEngaged ? 'text-[#F59E0B]' : 'text-[#9AA1AA]'
                }`}
              >
                {audioMeter.limiterEngaged ? 'Limiter Engaged' : 'Headroom Nominal'}
              </span>
            </div>
            <DbMeterBar
              label="Internal Audio"
              dbValue={audioMeter.internalRmsDb}
              active={audioMeter.internalTrackActive}
            />
            <DbMeterBar
              label="Microphone"
              dbValue={audioMeter.micRmsDb}
              active={audioMeter.micTrackActive}
            />
            <DbMeterBar
              label="Master Mixed Output"
              dbValue={audioMeter.masterPeakDb}
              active={audioMeter.internalTrackActive || audioMeter.micTrackActive}
              highlightPeak={audioMeter.limiterEngaged}
            />
          </SoftInset>
        </SoftSurface>
      </div>

      {/* Storage Quota & Capacity Bar */}
      <SoftSurface>
        <div className="flex flex-col justify-between gap-4 sm:flex-row sm:items-center">
          <div className="flex items-center gap-3">
            <div className="neu-inset flex h-10 w-10 shrink-0 items-center justify-center rounded-xl">
              <HardDrive
                className={`h-5 w-5 ${isLowStorage ? 'text-[#F59E0B]' : 'text-[#CBD2D9]'}`}
              />
            </div>
            <div>
              <div className="text-sm font-semibold text-[#F1F3F5]">
                Penyimpanan Lokal (IndexedDB)
              </div>
              <div className="font-mono-tabular text-xs text-[#9AA1AA]">
                {capabilities?.storage.supported
                  ? `Tersedia ${formatBytes(availableBytes)} dari ${formatBytes(
                      capabilities.storage.quotaBytes
                    )}${
                      estimatedMinutes !== null
                        ? ` · Estimasi ~${estimatedMinutes} menit pada ${config.bitrateMbps} Mbps`
                        : ''
                    }`
                  : 'Browser tidak melaporkan kuota penyimpanan secara eksplisit.'}
              </div>
            </div>
          </div>

          {isLowStorage ? (
            <span className="flex items-center gap-1.5 text-xs font-semibold text-[#F59E0B]">
              <AlertTriangle className="h-4 w-4" />
              Penyimpanan hampir penuh
            </span>
          ) : (
            <span className="flex items-center gap-1.5 text-xs text-[#9AA1AA]">
              <RefreshCw className="h-3.5 w-3.5" />
              Auto-recovery aktif
            </span>
          )}
        </div>
      </SoftSurface>
    </div>
  );
};
