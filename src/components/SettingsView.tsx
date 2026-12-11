import React from 'react';
import {
  Cpu,
  HardDrive,
  Layers,
  Palette,
  Sliders,
  Volume2,
} from 'lucide-react';
import {
  computeRecommendedBitrateMbps,
  formatBytes,
} from '../engine/configDefaults';
import {
  AccentIntensity,
  CodecPreference,
  DeviceCapabilities,
  FpsOption,
  OrientationPreference,
  PendingRecoverySession,
  RecorderConfig,
  RecorderStatus,
  ResolutionOption,
  SampleRateOption,
  SmartPresetId,
} from '../types/recorder';
import {
  SegmentedControl,
  SoftInset,
  SoftSurface,
  SoftToggle,
} from './NeuPrimitives';

interface SettingsViewProps {
  config: RecorderConfig;
  status: RecorderStatus;
  capabilities: DeviceCapabilities | null;
  recoverySessions: PendingRecoverySession[];
  onUpdateConfig: (patch: Partial<RecorderConfig>) => void;
  onApplyPreset: (preset: SmartPresetId) => void;
  onDiscardRecovery: (sessionId: string) => void;
  onResetDefaults: () => void;
}

export const SettingsView: React.FC<SettingsViewProps> = ({
  config,
  status,
  capabilities,
  recoverySessions,
  onUpdateConfig,
  onApplyPreset,
  onDiscardRecovery,
  onResetDefaults,
}) => {
  const locked = status !== 'IDLE' && status !== 'COMPLETED' && status !== 'ERROR';

  return (
    <div className="space-y-6">
      <header className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="font-display text-2xl font-bold text-[#F1F3F5]">Settings</h1>
          <p className="text-sm text-[#9AA1AA]">
            Seluruh pengaturan langsung tersinkronisasi ke mesin perekaman dan penyimpanan lokal.
          </p>
        </div>

        <button
          type="button"
          disabled={locked}
          onClick={onResetDefaults}
          className="neu-raised-sm min-h-[44px] rounded-xl px-4 py-2 text-xs font-medium text-[#CBD2D9] hover:text-white disabled:opacity-40 cursor-pointer"
        >
          Reset Default
        </button>
      </header>

      <div className="grid gap-6 lg:grid-cols-2">
        {/* 1. Recording */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center gap-2.5">
            <Sliders className="h-4 w-4 text-[#FF4D4D]" />
            <h2 className="font-display text-base font-semibold text-[#F1F3F5]">Recording</h2>
          </div>

          <div className="space-y-1.5">
            <label className="text-xs font-medium text-[#CBD2D9]">Resolution</label>
            <SegmentedControl<ResolutionOption>
              ariaLabel="Settings Resolution"
              disabled={locked}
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

          <div className="space-y-1.5">
            <label className="text-xs font-medium text-[#CBD2D9]">Target FPS</label>
            <SegmentedControl<FpsOption>
              ariaLabel="Settings FPS"
              disabled={locked}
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

          <div className="space-y-1.5">
            <label className="text-xs font-medium text-[#CBD2D9]">Codec</label>
            <SegmentedControl<CodecPreference>
              ariaLabel="Settings Codec"
              disabled={locked}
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

          <div className="space-y-1.5">
            <label className="text-xs font-medium text-[#CBD2D9]">Orientation</label>
            <SegmentedControl<OrientationPreference>
              ariaLabel="Orientation"
              disabled={locked}
              value={config.orientation}
              onChange={(orientation) => onUpdateConfig({ orientation })}
              options={[
                { value: 'auto', label: 'Auto' },
                { value: 'landscape', label: 'Landscape' },
                { value: 'portrait', label: 'Portrait' },
              ]}
            />
          </div>

          <div className="space-y-2 pt-1">
            <div className="flex justify-between text-xs">
              <span className="font-medium text-[#CBD2D9]">Bitrate</span>
              <span className="font-mono-tabular font-semibold text-[#F1F3F5]">
                {config.bitrateMbps} Mbps
              </span>
            </div>
            <input
              type="range"
              min={8}
              max={30}
              step={1}
              disabled={locked}
              value={config.bitrateMbps}
              onChange={(e) => onUpdateConfig({ bitrateMbps: Number(e.target.value) })}
              className="neu-range w-full"
            />
          </div>
        </SoftSurface>

        {/* 2. Audio */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center gap-2.5">
            <Volume2 className="h-4 w-4 text-[#FF4D4D]" />
            <h2 className="font-display text-base font-semibold text-[#F1F3F5]">Audio</h2>
          </div>

          <SoftToggle
            label="Internal Audio"
            description="Menangkap audio sistem atau tab browser saat izin diberikan."
            checked={config.internalAudioEnabled}
            disabled={locked}
            onChange={(internalAudioEnabled) => onUpdateConfig({ internalAudioEnabled })}
          />

          <div className="px-3">
            <div className="mb-1 flex justify-between text-xs text-[#9AA1AA]">
              <span>Volume Internal Audio</span>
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

          <SoftToggle
            label="Microphone"
            description="Gabungkan narasi mikrofon secara sinkron dengan video."
            checked={config.micEnabled}
            disabled={locked}
            onChange={(micEnabled) => onUpdateConfig({ micEnabled })}
          />

          <div className="px-3">
            <div className="mb-1 flex justify-between text-xs text-[#9AA1AA]">
              <span>Volume Mikrofon</span>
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

          <div className="space-y-1.5 pt-1">
            <label className="text-xs font-medium text-[#CBD2D9]">Sample Rate</label>
            <SegmentedControl<SampleRateOption>
              ariaLabel="Audio Sample Rate"
              disabled={locked}
              value={config.sampleRate}
              onChange={(sampleRate) => onUpdateConfig({ sampleRate })}
              options={[
                { value: 44100, label: '44.1 kHz' },
                { value: 48000, label: '48 kHz' },
              ]}
            />
          </div>

          <SoftToggle
            label="Soft-Clipping Limiter"
            description="Menghaluskan puncak audio gabungan agar bebas clipping."
            checked={config.softClipEnabled}
            onChange={(softClipEnabled) => onUpdateConfig({ softClipEnabled })}
          />
        </SoftSurface>

        {/* 3. Floating Overlay */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center gap-2.5">
            <Layers className="h-4 w-4 text-[#FF4D4D]" />
            <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
              Floating Overlay
            </h2>
          </div>

          <SoftToggle
            label="Aktifkan Floating Pill"
            description="Tampilkan kontrol melayang ringkas dengan Radial Menu saat merekam."
            checked={config.overlayEnabled}
            onChange={(overlayEnabled) => onUpdateConfig({ overlayEnabled })}
          />

          <SoftToggle
            label="Auto-Dim Overlay"
            description="Redupkan opasitas pill secara otomatis setelah 4 detik tanpa sentuhan."
            checked={config.overlayAutoDim}
            disabled={!config.overlayEnabled}
            onChange={(overlayAutoDim) => onUpdateConfig({ overlayAutoDim })}
          />

          <div className="px-3">
            <div className="mb-1 flex justify-between text-xs text-[#9AA1AA]">
              <span>Transparansi Overlay</span>
              <span className="font-mono-tabular">
                {Math.round(config.overlayOpacity * 100)}%
              </span>
            </div>
            <input
              type="range"
              min={0.45}
              max={1}
              step={0.05}
              disabled={!config.overlayEnabled}
              value={config.overlayOpacity}
              onChange={(e) => onUpdateConfig({ overlayOpacity: Number(e.target.value) })}
              className="neu-range w-full"
            />
          </div>

          <SoftToggle
            label="Sembunyikan Saat Perekaman Dimulai"
            description="Mencegah pill ikut terekam ketika merekam tab aplikasi ini."
            checked={config.overlayHideDuringCapture}
            disabled={!config.overlayEnabled}
            onChange={(overlayHideDuringCapture) =>
              onUpdateConfig({ overlayHideDuringCapture })
            }
          />

          <SoftToggle
            label="Opsi Mini Controller (Document PiP)"
            description={
              capabilities?.documentPipSupported
                ? 'Menampilkan tombol pop-out jendela kontrol terpisah di Radial Menu.'
                : 'Tidak didukung oleh browser saat ini.'
            }
            checked={config.overlayPreferPip}
            disabled={!config.overlayEnabled || !capabilities?.documentPipSupported}
            onChange={(overlayPreferPip) => onUpdateConfig({ overlayPreferPip })}
          />
        </SoftSurface>

        {/* 4. Performance */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center gap-2.5">
            <Cpu className="h-4 w-4 text-[#FF4D4D]" />
            <h2 className="font-display text-base font-semibold text-[#F1F3F5]">Performance</h2>
          </div>

          <div className="space-y-1.5">
            <label className="text-xs font-medium text-[#CBD2D9]">Smart Preset</label>
            <SegmentedControl<SmartPresetId>
              ariaLabel="Smart Preset"
              disabled={locked}
              value={config.preset}
              onChange={onApplyPreset}
              options={[
                { value: 'smooth', label: 'Smooth' },
                { value: 'balanced', label: 'Balanced' },
                { value: 'high', label: 'High' },
                { value: 'ultra', label: 'Ultra' },
                { value: 'native', label: 'Native' },
              ]}
            />
          </div>

          <SoftToggle
            label="Peringatan Thermal & Frame-Drop"
            description="Tawarkan penyesuaian FPS/resolusi saat frame drop meningkat."
            checked={config.thermalWarningEnabled}
            onChange={(thermalWarningEnabled) => onUpdateConfig({ thermalWarningEnabled })}
          />

          <SoftToggle
            label="Prioritaskan Hardware Encoder"
            description="Meminta jalur akselerasi GPU melalui VideoCapabilities / WebCodecs."
            checked={config.preferHardwareEncoder}
            disabled={locked}
            onChange={(preferHardwareEncoder) => onUpdateConfig({ preferHardwareEncoder })}
          />

          <SoftToggle
            label="Live Performance Monitor"
            description="Ukur FPS aktual dan dropped frames via requestVideoFrameCallback."
            checked={config.performanceMonitorEnabled}
            onChange={(performanceMonitorEnabled) =>
              onUpdateConfig({ performanceMonitorEnabled })
            }
          />

          <SoftToggle
            label="Live Preview Monitor di Dashboard"
            description="Nonaktifkan untuk mengurangi beban kompositor saat merekam game."
            checked={config.showLiveMonitor}
            onChange={(showLiveMonitor) => onUpdateConfig({ showLiveMonitor })}
          />
        </SoftSurface>

        {/* 5. Storage */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center gap-2.5">
            <HardDrive className="h-4 w-4 text-[#FF4D4D]" />
            <h2 className="font-display text-base font-semibold text-[#F1F3F5]">Storage</h2>
          </div>

          <div className="space-y-1.5">
            <label htmlFor="file-prefix-input" className="text-xs font-medium text-[#CBD2D9]">
              Prefix Nama File
            </label>
            <input
              id="file-prefix-input"
              type="text"
              value={config.filePrefix}
              onChange={(e) => onUpdateConfig({ filePrefix: e.target.value })}
              className="neu-inset min-h-[44px] w-full rounded-xl px-3.5 font-mono-tabular text-sm text-[#F1F3F5] focus:outline-none focus:ring-1 focus:ring-[#E53935]"
            />
            <div className="font-mono-tabular text-[11px] text-[#7C848E]">
              Format: {config.filePrefix || 'NDRARECORDER'}_YYYY-MM-DD_HH-MM-SS.
              {capabilities?.bestCodec?.extension ?? 'webm'}
            </div>
          </div>

          <div className="space-y-2">
            <div className="flex justify-between text-xs">
              <span className="font-medium text-[#CBD2D9]">Ambang Peringatan Penyimpanan</span>
              <span className="font-mono-tabular font-semibold text-[#F1F3F5]">
                {config.storageWarningThresholdMb} MB
              </span>
            </div>
            <input
              type="range"
              min={128}
              max={2048}
              step={128}
              value={config.storageWarningThresholdMb}
              onChange={(e) =>
                onUpdateConfig({ storageWarningThresholdMb: Number(e.target.value) })
              }
              className="neu-range w-full"
            />
          </div>

          <SoftInset className="space-y-1">
            <div className="text-xs font-medium text-[#CBD2D9]">Status Kuota Browser</div>
            <div className="font-mono-tabular text-xs text-[#9AA1AA]">
              {capabilities?.storage.supported
                ? `Terpakai ${formatBytes(capabilities.storage.usageBytes)} · Tersedia ${formatBytes(
                    capabilities.storage.availableBytes
                  )}`
                : 'Kuota penyimpanan browser tidak diekspos oleh engine ini.'}
            </div>
          </SoftInset>

          {recoverySessions.length > 0 ? (
            <div className="neu-inset flex items-center justify-between gap-3 rounded-xl px-3.5 py-2.5 text-xs">
              <span className="text-[#F59E0B]">
                {recoverySessions.length} sesi recovery tertunda
              </span>
              <button
                type="button"
                onClick={() => onDiscardRecovery(recoverySessions[0].sessionId)}
                className="text-[#F1F3F5] hover:text-[#FF4D4D] cursor-pointer"
              >
                Bersihkan
              </button>
            </div>
          ) : null}
        </SoftSurface>

        {/* 6. Appearance */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center gap-2.5">
            <Palette className="h-4 w-4 text-[#FF4D4D]" />
            <h2 className="font-display text-base font-semibold text-[#F1F3F5]">Appearance</h2>
          </div>

          <SoftInset className="flex items-center justify-between">
            <div>
              <div className="text-sm font-medium text-[#F1F3F5]">Dark Soft UI Theme</div>
              <div className="text-xs text-[#9AA1AA]">
                Base graphite #262A2F dengan kontras terkalibrasi.
              </div>
            </div>
            <span className="font-mono-tabular text-xs font-semibold text-[#FF4D4D]">
              Crimson Ember
            </span>
          </SoftInset>

          <div className="space-y-1.5">
            <label className="text-xs font-medium text-[#CBD2D9]">Intensitas Aksen</label>
            <SegmentedControl<AccentIntensity>
              ariaLabel="Intensitas Aksen"
              value={config.accentIntensity}
              onChange={(accentIntensity) => onUpdateConfig({ accentIntensity })}
              options={[
                { value: 'studio', label: 'Studio Matte' },
                { value: 'vivid', label: 'Vivid Ember' },
              ]}
            />
          </div>

          <SoftToggle
            label="Haptic Feedback"
            description="Getar halus pada tombol kontrol jika didukung perangkat."
            checked={config.hapticFeedback}
            onChange={(hapticFeedback) => onUpdateConfig({ hapticFeedback })}
          />

          <SoftToggle
            label="Kurangi Animasi Transisi"
            description="Meminimalkan gerak transisi UI untuk fokus maksimal."
            checked={config.reducedAnimations}
            onChange={(reducedAnimations) => onUpdateConfig({ reducedAnimations })}
          />
        </SoftSurface>
      </div>
    </div>
  );
};
