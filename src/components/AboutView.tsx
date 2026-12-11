import React, { useMemo, useState } from 'react';
import {
  CheckCircle2,
  Code2,
  Download,
  FolderOpen,
  Info,
  RefreshCw,
  ShieldAlert,
  XCircle,
} from 'lucide-react';
import { formatBytes } from '../engine/configDefaults';
import { buildZipBlob } from '../engine/zipBuilder';
import { DeviceCapabilities } from '../types/recorder';
import { SoftInset, SoftSurface } from './NeuPrimitives';

const ANDROID_PROJECT_FILES = import.meta.glob(
  ['/NDRARECORDER/**/*', '!/NDRARECORDER/**/*.jar'],
  {
    query: '?raw',
    import: 'default',
    eager: true,
  }
) as Record<string, string>;

const ANDROID_BINARY_FILES = import.meta.glob('/NDRARECORDER/**/*.jar', {
  query: '?url',
  import: 'default',
  eager: true,
}) as Record<string, string>;

interface AboutViewProps {
  capabilities: DeviceCapabilities | null;
  onRefreshCapabilities: () => Promise<void>;
}

export const AboutView: React.FC<AboutViewProps> = ({
  capabilities,
  onRefreshCapabilities,
}) => {
  const [refreshing, setRefreshing] = useState(false);

  const projectEntries = useMemo(
    () =>
      Object.entries(ANDROID_PROJECT_FILES)
        .map(([path, content]) => ({
          path: path.replace(/^\/+/, ''),
          content,
        }))
        .sort((a, b) => a.path.localeCompare(b.path)),
    []
  );

  const [selectedFilePath, setSelectedFilePath] = useState<string>(
    () => projectEntries[0]?.path ?? ''
  );

  const selectedFile = useMemo(
    () => projectEntries.find((f) => f.path === selectedFilePath) ?? projectEntries[0] ?? null,
    [projectEntries, selectedFilePath]
  );

  const handleRefresh = async () => {
    setRefreshing(true);
    try {
      await onRefreshCapabilities();
    } finally {
      setRefreshing(false);
    }
  };

  const handleDownloadAndroidZip = async () => {
    if (projectEntries.length === 0) return;
    const binaryEntries = await Promise.all(
      Object.entries(ANDROID_BINARY_FILES).map(async ([path, url]) => {
        const res = await fetch(url);
        const buf = await res.arrayBuffer();
        return {
          path: path.replace(/^\/+/, ''),
          content: new Uint8Array(buf),
        };
      })
    );
    const blob = buildZipBlob([...projectEntries, ...binaryEntries]);
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = 'NDRARECORDER_Android_Project.zip';
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    window.setTimeout(() => URL.revokeObjectURL(url), 1500);
  };

  return (
    <div className="space-y-6">
      <header className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="font-display text-2xl font-bold text-[#F1F3F5]">About NDRARECORDER</h1>
          <p className="text-sm text-[#9AA1AA]">
            High Quality Recording · Smooth Gameplay · Reliable Performance
          </p>
        </div>

        <button
          type="button"
          onClick={() => void handleRefresh()}
          disabled={refreshing}
          className="neu-raised-sm flex min-h-[44px] items-center gap-2 rounded-xl px-4 py-2 text-xs font-medium text-[#F1F3F5] hover:text-[#FF4D4D] whitespace-nowrap shrink-0 cursor-pointer"
        >
          <RefreshCw className={`h-4 w-4 ${refreshing ? 'animate-spin' : ''}`} />
          Uji Ulang Hardware
        </button>
      </header>

      {/* Native Android Studio Project Export & Code Browser */}
      <SoftSurface className="space-y-4">
        <div className="flex flex-wrap items-center justify-between gap-3">
          <div className="flex items-center gap-2.5">
            <FolderOpen className="h-4 w-4 text-[#FF4D4D]" />
            <div>
              <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
                Proyek Android Native (Kotlin · Jetpack Compose · C++ NDK)
              </h2>
              <p className="font-mono-tabular text-xs text-[#9AA1AA]">
                Package com.example.rec120 · Min SDK 29 (Android 10) · Target SDK 35 ·{' '}
                {projectEntries.length} file sumber
              </p>
            </div>
          </div>

          <button
            type="button"
            disabled={projectEntries.length === 0}
            onClick={() => void handleDownloadAndroidZip()}
            className="flex min-h-[44px] items-center gap-2 rounded-xl bg-gradient-to-br from-[#FF4D4D] to-[#C62828] px-4 py-2 text-xs font-semibold text-white neu-ember-glow whitespace-nowrap shrink-0 cursor-pointer disabled:opacity-40"
          >
            <Download className="h-4 w-4" />
            Unduh Android Project (.zip)
          </button>
        </div>

        <p className="text-xs leading-relaxed text-[#CBD2D9]">
          Seluruh modul Android native (<span className="font-mono-tabular">MediaProjection</span>,{' '}
          <span className="font-mono-tabular">VirtualDisplay</span>,{' '}
          <span className="font-mono-tabular">MediaCodec</span> Surface encoder,{' '}
          <span className="font-mono-tabular">AudioPlaybackCapture</span> +{' '}
          <span className="font-mono-tabular">native-lib.cpp</span> soft-clipping mixer,{' '}
          <span className="font-mono-tabular">MediaMuxer</span>,{' '}
          <span className="font-mono-tabular">OverlayController</span>, dan UI Compose) tersedia
          lengkap di direktori <span className="font-mono-tabular">NDRARECORDER/</span>. Buka di
          Android Studio (dengan Android SDK 35 dan NDK/CMake terpasang) lalu jalankan{' '}
          <span className="font-mono-tabular">./gradlew assembleDebug</span> untuk menghasilkan APK.
        </p>

        {projectEntries.length > 0 ? (
          <div className="grid gap-3 lg:grid-cols-12">
            <div className="neu-inset max-h-72 overflow-y-auto rounded-xl p-2 lg:col-span-5">
              {projectEntries.map((file) => {
                const active = selectedFile?.path === file.path;
                return (
                  <button
                    key={file.path}
                    type="button"
                    onClick={() => setSelectedFilePath(file.path)}
                    className={`flex w-full items-center gap-2 rounded-lg px-2.5 py-2 text-left font-mono-tabular text-[11px] transition-colors cursor-pointer ${
                      active
                        ? 'bg-[#323840] text-[#FF4D4D]'
                        : 'text-[#CBD2D9] hover:bg-white/[0.03]'
                    }`}
                  >
                    <Code2 className="h-3.5 w-3.5 shrink-0 opacity-75" />
                    <span className="truncate">{file.path}</span>
                  </button>
                );
              })}
            </div>

            <div className="neu-inset max-h-72 overflow-auto rounded-xl p-3.5 lg:col-span-7">
              {selectedFile ? (
                <>
                  <div className="mb-2 border-b border-white/[0.06] pb-1.5 font-mono-tabular text-[11px] text-[#9AA1AA]">
                    {selectedFile.path}
                  </div>
                  <pre className="font-mono-tabular text-[11px] leading-relaxed text-[#E2E6EB] whitespace-pre-wrap break-words">
                    {selectedFile.content}
                  </pre>
                </>
              ) : null}
            </div>
          </div>
        ) : null}
      </SoftSurface>

      <SoftSurface className="space-y-3">
        <div className="flex items-center gap-2">
          <Info className="h-4 w-4 text-[#FF4D4D]" />
          <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
            Arsitektur & Prinsip Mesin
          </h2>
        </div>
        <p className="text-sm leading-relaxed text-[#CBD2D9]">
          NDRARECORDER dirancang untuk perekaman layar berkinerja tinggi dengan meminimalkan beban
          CPU pada alur utama. Jalur audio menggabungkan audio internal dan mikrofon melalui
          mixer dengan <span className="font-medium text-[#F1F3F5]">soft-clipping limiter</span>{' '}
          serta satu basis waktu monotonik agar durasi rekaman dan posisi bookmark tetap sinkron
          saat fitur Pause dan Resume digunakan.
        </p>
      </SoftSurface>

      {/* Live Device Capability Diagnostics */}
      <SoftSurface className="space-y-4">
        <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
          Diagnostik Perangkat & Browser Aktual
        </h2>

        {capabilities ? (
          <>
            <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Lingkungan</div>
                <div className="mt-1 text-sm font-semibold text-[#F1F3F5]">
                  {capabilities.platformLabel}
                </div>
              </SoftInset>
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Resolusi & DPR</div>
                <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                  {capabilities.screenWidth}x{capabilities.screenHeight} ({capabilities.devicePixelRatio}x)
                </div>
              </SoftInset>
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Refresh Rate Terukur</div>
                <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                  {capabilities.measuredRefreshHz} Hz
                </div>
              </SoftInset>
              <SoftInset>
                <div className="text-[11px] text-[#9AA1AA]">Kuota Tersedia</div>
                <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                  {capabilities.storage.supported
                    ? formatBytes(capabilities.storage.availableBytes)
                    : 'Tidak diekspos'}
                </div>
              </SoftInset>
            </div>

            <div className="space-y-2">
              <h3 className="text-xs font-semibold text-[#CBD2D9]">
                Matriks Dukungan Codec & Hardware Encoder
              </h3>
              <div className="divide-y divide-white/[0.06] neu-inset rounded-xl px-4">
                {capabilities.codecs.map((codec) => (
                  <div
                    key={codec.id}
                    className="flex flex-wrap items-center justify-between gap-2 py-2.5 text-xs"
                  >
                    <div>
                      <div className="font-medium text-[#F1F3F5]">{codec.label}</div>
                      <div className="font-mono-tabular text-[11px] text-[#7C848E]">
                        {codec.mimeType}
                      </div>
                    </div>
                    <div className="flex items-center gap-3">
                      {codec.hardwareAccelerated !== null ? (
                        <span className="font-mono-tabular text-[11px] text-[#9AA1AA]">
                          {codec.hardwareAccelerated ? 'HW Capable' : 'SW Fallback'}
                        </span>
                      ) : null}
                      {codec.supported ? (
                        <span className="flex items-center gap-1 font-medium text-[#10B981]">
                          <CheckCircle2 className="h-3.5 w-3.5" />
                          Didukung
                        </span>
                      ) : (
                        <span className="flex items-center gap-1 text-[#7C848E]">
                          <XCircle className="h-3.5 w-3.5" />
                          Tidak Tersedia
                        </span>
                      )}
                    </div>
                  </div>
                ))}
              </div>
            </div>
          </>
        ) : (
          <SoftInset className="text-xs text-[#9AA1AA]">Memeriksa kapabilitas...</SoftInset>
        )}
      </SoftSurface>

      {/* Honest Platform Limitations */}
      <SoftSurface className="space-y-3">
        <div className="flex items-center gap-2">
          <ShieldAlert className="h-4 w-4 text-[#F59E0B]" />
          <h2 className="font-display text-base font-semibold text-[#F1F3F5]">
            Batasan Sistem & Transparansi Hardware
          </h2>
        </div>
        <ul className="space-y-2 text-xs leading-relaxed text-[#CBD2D9]">
          <li>
            • Perekaman 90 FPS atau 120 FPS bergantung pada refresh rate panel aktif dan kemampuan
            encoder perangkat. Pada layar 60 Hz, FPS aktual dibatasi pada 60 FPS.
          </li>
          <li>
            • Tangkapan internal audio mengikuti kebijakan aplikasi sumber (Android 10+
            ALLOW_CAPTURE_BY_ALL) dan izin sistem operasi.
          </li>
          <li>
            • Environment preview ini berjalan di container Linux Web (tanpa Android SDK/JDK/Gradle),
            sehingga kompilasi APK dijalankan di Android Studio atau mesin build Android lokal
            menggunakan proyek yang dapat diunduh di atas.
          </li>
        </ul>
      </SoftSurface>
    </div>
  );
};
