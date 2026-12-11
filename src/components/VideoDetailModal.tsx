import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  ArrowLeft,
  Bookmark,
  Download,
  Film,
  Scissors,
  Share2,
  Trash2,
} from 'lucide-react';
import {
  buildRecordingFilename,
  formatBytes,
  formatDurationMs,
} from '../engine/configDefaults';
import {
  exportTrimmedClipSegment,
  extractThumbnailAndMediaMeta,
} from '../engine/storageEngine';
import { BookmarkEntry, RecordingEntry } from '../types/recorder';
import { SoftInset, SoftSurface } from './NeuPrimitives';

interface VideoDetailModalProps {
  entry: RecordingEntry;
  webShareSupported: boolean;
  onClose: () => void;
  onDelete: (id: string) => Promise<void>;
  onUpdateBookmarks: (id: string, bookmarks: BookmarkEntry[]) => Promise<void>;
  onSaveTrimmedEntry: (newEntry: RecordingEntry) => Promise<void>;
}

export const VideoDetailModal: React.FC<VideoDetailModalProps> = ({
  entry,
  webShareSupported,
  onClose,
  onDelete,
  onUpdateBookmarks,
  onSaveTrimmedEntry,
}) => {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const videoUrl = useMemo(() => URL.createObjectURL(entry.blob), [entry.blob]);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const [newBookmarkLabel, setNewBookmarkLabel] = useState('');
  const [trimOpen, setTrimOpen] = useState(false);
  const [trimStartMs, setTrimStartMs] = useState(0);
  const [trimEndMs, setTrimEndMs] = useState(entry.durationMs);
  const [trimProgress, setTrimProgress] = useState<number | null>(null);
  const [trimError, setTrimError] = useState<string | null>(null);
  const [trimSuccess, setTrimSuccess] = useState<string | null>(null);

  useEffect(() => {
    return () => {
      URL.revokeObjectURL(videoUrl);
    };
  }, [videoUrl]);

  useEffect(() => {
    setTrimStartMs(0);
    setTrimEndMs(entry.durationMs);
  }, [entry.id, entry.durationMs]);

  const handleDownload = () => {
    const a = document.createElement('a');
    a.href = videoUrl;
    a.download = entry.filename;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
  };

  const handleShare = async () => {
    if (!webShareSupported) return;
    try {
      const file = new File([entry.blob], entry.filename, { type: entry.mimeType });
      if (navigator.canShare && navigator.canShare({ files: [file] })) {
        await navigator.share({
          title: entry.filename,
          files: [file],
        });
      }
    } catch {
      // User dismissed share sheet
    }
  };

  const handleJumpToBookmark = (ms: number) => {
    if (!videoRef.current) return;
    videoRef.current.currentTime = Math.max(0, ms / 1000);
    void videoRef.current.play().catch(() => {});
  };

  const handleAddBookmarkAtPlayhead = async () => {
    const currentMs = videoRef.current
      ? Math.round(videoRef.current.currentTime * 1000)
      : 0;
    const index = entry.bookmarks.length + 1;
    const created: BookmarkEntry = {
      id: `bm_${Date.now()}_${index}`,
      relativeMs: currentMs,
      wallClockIso: new Date().toISOString(),
      label: newBookmarkLabel.trim() || `Highlight ${index}`,
    };
    const updated = [...entry.bookmarks, created].sort((a, b) => a.relativeMs - b.relativeMs);
    setNewBookmarkLabel('');
    await onUpdateBookmarks(entry.id, updated);
  };

  const handleRemoveBookmark = async (bmId: string) => {
    const updated = entry.bookmarks.filter((b) => b.id !== bmId);
    await onUpdateBookmarks(entry.id, updated);
  };

  const handleRunTrim = async () => {
    setTrimError(null);
    setTrimSuccess(null);
    setTrimProgress(0);
    try {
      const trimmedBlob = await exportTrimmedClipSegment(
        entry,
        trimStartMs,
        trimEndMs,
        (pct) => setTrimProgress(pct)
      );
      const probed = await extractThumbnailAndMediaMeta(
        trimmedBlob,
        entry.width,
        entry.height,
        Math.max(500, trimEndMs - trimStartMs)
      );
      const clipFilename = buildRecordingFilename('NDRARECORDER_CLIP', entry.extension);
      const newEntry: RecordingEntry = {
        ...entry,
        id: `clip_${Date.now()}`,
        filename: clipFilename,
        blob: trimmedBlob,
        thumbnailDataUrl: probed.thumbnailDataUrl,
        durationMs: probed.durationMs,
        sizeBytes: trimmedBlob.size,
        createdAt: new Date().toISOString(),
        bookmarks: entry.bookmarks
          .filter((b) => b.relativeMs >= trimStartMs && b.relativeMs <= trimEndMs)
          .map((b) => ({ ...b, relativeMs: b.relativeMs - trimStartMs })),
      };
      await onSaveTrimmedEntry(newEntry);
      setTrimProgress(null);
      setTrimSuccess(`Klip hasil trim disimpan sebagai ${clipFilename}.`);
    } catch (err) {
      setTrimProgress(null);
      setTrimError(err instanceof Error ? err.message : 'Gagal mengekspor klip.');
    }
  };

  const audioSummary = [
    entry.hasInternalAudio ? 'Internal Audio' : null,
    entry.hasMicAudio ? 'Microphone' : null,
  ]
    .filter(Boolean)
    .join(' + ') || 'Video Only (Silent)';

  return (
    <div className="space-y-6">
      {/* Top Bar */}
      <div className="flex flex-wrap items-center justify-between gap-3">
        <button
          type="button"
          onClick={onClose}
          className="neu-raised-sm flex min-h-[44px] items-center gap-2 rounded-xl px-4 py-2 text-sm font-medium text-[#F1F3F5] hover:text-[#FF4D4D] whitespace-nowrap shrink-0 cursor-pointer"
        >
          <ArrowLeft className="h-4 w-4" />
          Kembali ke Gallery
        </button>

        <div className="flex flex-wrap items-center gap-2.5">
          <button
            type="button"
            onClick={handleDownload}
            className="flex min-h-[44px] items-center gap-2 rounded-xl bg-[#E53935] px-4 py-2 text-xs font-semibold text-white whitespace-nowrap shrink-0 hover:bg-[#FF4D4D] cursor-pointer"
          >
            <Download className="h-4 w-4" />
            Unduh Video
          </button>

          {webShareSupported ? (
            <button
              type="button"
              onClick={() => void handleShare()}
              className="neu-raised-sm flex min-h-[44px] items-center gap-2 rounded-xl px-4 py-2 text-xs font-medium text-[#F1F3F5] whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Share2 className="h-4 w-4" />
              Bagikan
            </button>
          ) : null}

          <button
            type="button"
            onClick={() => setTrimOpen((p) => !p)}
            className="neu-raised-sm flex min-h-[44px] items-center gap-2 rounded-xl px-4 py-2 text-xs font-medium text-[#CBD2D9] hover:text-white whitespace-nowrap shrink-0 cursor-pointer"
          >
            <Scissors className="h-4 w-4" />
            Trim Klip
          </button>

          {!confirmDelete ? (
            <button
              type="button"
              onClick={() => setConfirmDelete(true)}
              className="neu-raised-sm flex min-h-[44px] items-center gap-2 rounded-xl px-4 py-2 text-xs font-medium text-[#FF4D4D] whitespace-nowrap shrink-0 cursor-pointer"
            >
              <Trash2 className="h-4 w-4" />
              Hapus
            </button>
          ) : (
            <div className="flex items-center gap-2">
              <button
                type="button"
                onClick={() => void onDelete(entry.id)}
                className="min-h-[44px] rounded-xl bg-[#E53935] px-4 py-2 text-xs font-semibold text-white whitespace-nowrap shrink-0 cursor-pointer"
              >
                Konfirmasi Hapus
              </button>
              <button
                type="button"
                onClick={() => setConfirmDelete(false)}
                className="neu-raised-sm min-h-[44px] rounded-xl px-3 py-2 text-xs text-[#CBD2D9] whitespace-nowrap shrink-0 cursor-pointer"
              >
                Batal
              </button>
            </div>
          )}
        </div>
      </div>

      {/* Video Player */}
      <SoftSurface className="space-y-4">
        <div className="neu-inset overflow-hidden rounded-xl bg-[#15181B]">
          <video
            ref={videoRef}
            src={videoUrl}
            controls
            playsInline
            className="max-h-[540px] w-full object-contain"
          />
        </div>

        <div className="flex flex-wrap items-center justify-between gap-2">
          <h2 className="font-display text-lg font-bold text-[#F1F3F5] break-all">
            {entry.filename}
          </h2>
          <span className="font-mono-tabular text-xs text-[#9AA1AA]">
            {new Date(entry.createdAt).toLocaleString('id-ID')}
          </span>
        </div>
      </SoftSurface>

      {/* Optional Trim Module */}
      {trimOpen ? (
        <SoftSurface className="space-y-4">
          <div className="flex items-center justify-between gap-3">
            <div>
              <h3 className="font-display text-base font-semibold text-[#F1F3F5]">
                Potong Segmen Klip
              </h3>
              <p className="text-xs text-[#9AA1AA]">
                Ekspor segmen antar timestamp via browser MediaRecorder stream (durasi asli{' '}
                {formatDurationMs(entry.durationMs)}).
              </p>
            </div>
            <span className="font-mono-tabular text-xs font-semibold text-[#F1F3F5]">
              {formatDurationMs(trimStartMs)} — {formatDurationMs(trimEndMs)}
            </span>
          </div>

          <div className="grid gap-4 sm:grid-cols-2">
            <div className="space-y-1.5">
              <div className="flex justify-between text-xs text-[#CBD2D9]">
                <span>Titik Mulai (In)</span>
                <span className="font-mono-tabular">{formatDurationMs(trimStartMs)}</span>
              </div>
              <input
                type="range"
                min={0}
                max={Math.max(500, entry.durationMs - 500)}
                step={250}
                value={trimStartMs}
                onChange={(e) => {
                  const val = Number(e.target.value);
                  setTrimStartMs(Math.min(val, trimEndMs - 500));
                }}
                className="neu-range w-full"
              />
            </div>

            <div className="space-y-1.5">
              <div className="flex justify-between text-xs text-[#CBD2D9]">
                <span>Titik Selesai (Out)</span>
                <span className="font-mono-tabular">{formatDurationMs(trimEndMs)}</span>
              </div>
              <input
                type="range"
                min={500}
                max={Math.max(500, entry.durationMs)}
                step={250}
                value={trimEndMs}
                onChange={(e) => {
                  const val = Number(e.target.value);
                  setTrimEndMs(Math.max(val, trimStartMs + 500));
                }}
                className="neu-range w-full"
              />
            </div>
          </div>

          {trimError ? <p className="text-xs text-[#FF4D4D]">{trimError}</p> : null}
          {trimSuccess ? <p className="text-xs text-[#10B981]">{trimSuccess}</p> : null}

          <div className="flex items-center gap-3">
            <button
              type="button"
              disabled={trimProgress !== null}
              onClick={() => void handleRunTrim()}
              className="min-h-[44px] rounded-xl bg-[#E53935] px-4 py-2 text-xs font-semibold text-white hover:bg-[#FF4D4D] disabled:opacity-50 cursor-pointer"
            >
              {trimProgress !== null
                ? `Mengekspor Klip (${trimProgress}%)`
                : 'Ekspor Segmen ke Gallery'}
            </button>
          </div>
        </SoftSurface>
      ) : null}

      {/* Two-column Details: Authentic File Metadata + Bookmark Navigation */}
      <div className="grid gap-6 lg:grid-cols-2">
        <SoftSurface className="space-y-4">
          <div className="flex items-center gap-2">
            <Film className="h-4 w-4 text-[#FF4D4D]" />
            <h3 className="font-display text-base font-semibold text-[#F1F3F5]">
              Video Information
            </h3>
          </div>

          <div className="grid grid-cols-2 gap-3">
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">Durasi</div>
              <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                {formatDurationMs(entry.durationMs)}
              </div>
            </SoftInset>
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">Ukuran File</div>
              <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                {formatBytes(entry.sizeBytes)}
              </div>
            </SoftInset>
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">Resolusi</div>
              <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                {entry.width}x{entry.height}
              </div>
            </SoftInset>
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">FPS (Target / Aktual)</div>
              <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                {entry.targetFps} / {entry.actualAvgFps} FPS
              </div>
            </SoftInset>
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">Codec & Container</div>
              <div className="mt-1 truncate text-sm font-semibold text-[#F1F3F5]">
                {entry.codecLabel}
              </div>
            </SoftInset>
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">Bitrate Target</div>
              <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                {(entry.bitrateBps / 1_000_000).toFixed(0)} Mbps
              </div>
            </SoftInset>
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">Audio Track</div>
              <div className="mt-1 text-sm font-semibold text-[#F1F3F5]">{audioSummary}</div>
            </SoftInset>
            <SoftInset>
              <div className="text-[11px] text-[#9AA1AA]">Sample Rate · Dropped</div>
              <div className="font-mono-tabular mt-1 text-sm font-semibold text-[#F1F3F5]">
                {(entry.sampleRate / 1000).toFixed(1)} kHz · {entry.droppedFrames} drop
              </div>
            </SoftInset>
          </div>
        </SoftSurface>

        {/* Bookmarks Navigation */}
        <SoftSurface className="space-y-4">
          <div className="flex items-center justify-between gap-2">
            <div className="flex items-center gap-2">
              <Bookmark className="h-4 w-4 text-[#FF4D4D]" />
              <h3 className="font-display text-base font-semibold text-[#F1F3F5]">
                Bookmarks ({entry.bookmarks.length})
              </h3>
            </div>
          </div>

          <div className="flex gap-2">
            <input
              type="text"
              value={newBookmarkLabel}
              onChange={(e) => setNewBookmarkLabel(e.target.value)}
              placeholder="Label bookmark pada posisi player saat ini..."
              className="neu-inset min-h-[44px] flex-1 rounded-xl px-3.5 text-sm text-[#F1F3F5] placeholder-[#7C848E] focus:outline-none focus:ring-1 focus:ring-[#E53935]"
            />
            <button
              type="button"
              onClick={() => void handleAddBookmarkAtPlayhead()}
              className="neu-raised-sm min-h-[44px] rounded-xl px-4 py-2 text-xs font-semibold text-[#F1F3F5] hover:text-[#FF4D4D] whitespace-nowrap shrink-0 cursor-pointer"
            >
              Tandai
            </button>
          </div>

          {entry.bookmarks.length === 0 ? (
            <SoftInset>
              <p className="text-xs text-[#9AA1AA]">
                Belum ada bookmark pada rekaman ini. Tekan tombol Bookmark saat merekam atau
                tambahkan dari playhead video di atas.
              </p>
            </SoftInset>
          ) : (
            <div className="max-h-72 space-y-2 overflow-y-auto pr-1">
              {entry.bookmarks.map((bm) => (
                <div
                  key={bm.id}
                  className="neu-inset flex items-center justify-between gap-3 rounded-xl px-3.5 py-2.5"
                >
                  <button
                    type="button"
                    onClick={() => handleJumpToBookmark(bm.relativeMs)}
                    className="flex min-h-[36px] flex-1 items-center gap-3 text-left cursor-pointer group"
                  >
                    <span className="font-mono-tabular text-xs font-bold text-[#FF4D4D]">
                      {formatDurationMs(bm.relativeMs)}
                    </span>
                    <span className="truncate text-sm text-[#F1F3F5] group-hover:text-[#FF4D4D]">
                      {bm.label}
                    </span>
                  </button>
                  <button
                    type="button"
                    onClick={() => void handleRemoveBookmark(bm.id)}
                    aria-label={`Hapus bookmark ${bm.label}`}
                    className="flex h-9 w-9 items-center justify-center rounded-lg text-[#7C848E] hover:text-[#FF4D4D] cursor-pointer"
                  >
                    <Trash2 className="h-3.5 w-3.5" />
                  </button>
                </div>
              ))}
            </div>
          )}
        </SoftSurface>
      </div>
    </div>
  );
};
