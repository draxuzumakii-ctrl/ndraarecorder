import React, { useMemo, useState } from 'react';
import {
  Bookmark,
  Download,
  Film,
  Play,
  Search,
  Share2,
  Trash2,
  Video,
} from 'lucide-react';
import { formatBytes, formatDurationMs } from '../engine/configDefaults';
import { BookmarkEntry, RecordingEntry } from '../types/recorder';
import { SegmentedControl, SoftInset, SoftSurface } from './NeuPrimitives';
import { VideoDetailModal } from './VideoDetailModal';

type GalleryFilter = 'all' | 'bookmarked' | 'mp4' | 'webm';
type GallerySort = 'newest' | 'largest' | 'longest';

interface GalleryViewProps {
  recordings: RecordingEntry[];
  webShareSupported: boolean;
  onDeleteRecording: (id: string) => Promise<void>;
  onUpdateBookmarks: (id: string, bookmarks: BookmarkEntry[]) => Promise<void>;
  onSaveTrimmedEntry: (entry: RecordingEntry) => Promise<void>;
  onGoHome: () => void;
}

export const GalleryView: React.FC<GalleryViewProps> = ({
  recordings,
  webShareSupported,
  onDeleteRecording,
  onUpdateBookmarks,
  onSaveTrimmedEntry,
  onGoHome,
}) => {
  const [selectedId, setSelectedId] = useState<string | null>(null);
  const [filter, setFilter] = useState<GalleryFilter>('all');
  const [sortBy, setSortBy] = useState<GallerySort>('newest');
  const [query, setQuery] = useState('');
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);

  const selectedEntry = useMemo(
    () => recordings.find((r) => r.id === selectedId) ?? null,
    [recordings, selectedId]
  );

  const filteredList = useMemo(() => {
    const q = query.trim().toLowerCase();
    const list = recordings.filter((item) => {
      if (filter === 'bookmarked' && item.bookmarks.length === 0) return false;
      if (filter === 'mp4' && item.extension !== 'mp4') return false;
      if (filter === 'webm' && item.extension !== 'webm') return false;
      if (q && !item.filename.toLowerCase().includes(q) && !item.codecLabel.toLowerCase().includes(q)) {
        return false;
      }
      return true;
    });

    const sorted = [...list];
    if (sortBy === 'newest') {
      sorted.sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime());
    } else if (sortBy === 'largest') {
      sorted.sort((a, b) => b.sizeBytes - a.sizeBytes);
    } else if (sortBy === 'longest') {
      sorted.sort((a, b) => b.durationMs - a.durationMs);
    }
    return sorted;
  }, [recordings, filter, sortBy, query]);

  const handleQuickDownload = (entry: RecordingEntry) => {
    const url = URL.createObjectURL(entry.blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = entry.filename;
    document.body.appendChild(a);
    a.click();
    document.body.removeChild(a);
    window.setTimeout(() => URL.revokeObjectURL(url), 1000);
  };

  const handleQuickShare = async (entry: RecordingEntry) => {
    if (!webShareSupported) return;
    try {
      const file = new File([entry.blob], entry.filename, { type: entry.mimeType });
      if (navigator.canShare && navigator.canShare({ files: [file] })) {
        await navigator.share({ title: entry.filename, files: [file] });
      }
    } catch {
      // Cancelled
    }
  };

  if (selectedEntry) {
    return (
      <VideoDetailModal
        entry={selectedEntry}
        webShareSupported={webShareSupported}
        onClose={() => setSelectedId(null)}
        onDelete={async (id) => {
          await onDeleteRecording(id);
          setSelectedId(null);
        }}
        onUpdateBookmarks={onUpdateBookmarks}
        onSaveTrimmedEntry={onSaveTrimmedEntry}
      />
    );
  }

  return (
    <div className="space-y-6">
      <header className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="font-display text-2xl font-bold text-[#F1F3F5]">Gallery</h1>
          <p className="text-sm text-[#9AA1AA]">
            {recordings.length === 0
              ? 'Belum ada video rekaman di penyimpanan lokal.'
              : `${recordings.length} rekaman tersimpan · Total ${formatBytes(
                  recordings.reduce((sum, r) => sum + r.sizeBytes, 0)
                )}`}
          </p>
        </div>
      </header>

      {recordings.length === 0 ? (
        <SoftSurface className="flex flex-col items-center justify-center py-16 text-center">
          <div className="neu-inset mb-5 flex h-16 w-16 items-center justify-center rounded-2xl">
            <Video className="h-7 w-7 text-[#7C848E]" />
          </div>
          <h2 className="font-display text-lg font-semibold text-[#F1F3F5]">
            Belum Ada Rekaman
          </h2>
          <p className="mt-1.5 max-w-md text-sm text-[#9AA1AA]">
            Semua hasil perekaman layar disimpan langsung secara lokal dengan thumbnail dan
            metadata asli. Mulai rekaman pertama Anda dari dashboard Home.
          </p>
          <button
            type="button"
            onClick={onGoHome}
            className="mt-6 min-h-[44px] rounded-xl bg-gradient-to-br from-[#FF4D4D] to-[#C62828] px-6 py-2.5 text-sm font-semibold text-white neu-ember-glow cursor-pointer"
          >
            Buka Studio Perekaman
          </button>
        </SoftSurface>
      ) : (
        <>
          {/* Filter & Sort Bar */}
          <SoftSurface className="space-y-4">
            <div className="grid gap-3 lg:grid-cols-12 lg:items-center">
              <div className="relative lg:col-span-4">
                <Search className="pointer-events-none absolute left-3.5 top-1/2 h-4 w-4 -translate-y-1/2 text-[#7C848E]" />
                <input
                  type="search"
                  value={query}
                  onChange={(e) => setQuery(e.target.value)}
                  placeholder="Cari nama file atau codec..."
                  aria-label="Cari rekaman"
                  className="neu-inset min-h-[44px] w-full rounded-xl pl-10 pr-4 text-sm text-[#F1F3F5] placeholder-[#7C848E] focus:outline-none focus:ring-1 focus:ring-[#E53935]"
                />
              </div>

              <div className="lg:col-span-5">
                <SegmentedControl<GalleryFilter>
                  ariaLabel="Filter rekaman"
                  value={filter}
                  onChange={setFilter}
                  options={[
                    { value: 'all', label: 'Semua' },
                    { value: 'bookmarked', label: 'Bookmark' },
                    { value: 'mp4', label: 'MP4' },
                    { value: 'webm', label: 'WebM' },
                  ]}
                />
              </div>

              <div className="lg:col-span-3">
                <SegmentedControl<GallerySort>
                  ariaLabel="Urutkan rekaman"
                  value={sortBy}
                  onChange={setSortBy}
                  options={[
                    { value: 'newest', label: 'Terbaru' },
                    { value: 'largest', label: 'Ukuran' },
                    { value: 'longest', label: 'Durasi' },
                  ]}
                />
              </div>
            </div>
          </SoftSurface>

          {/* 2-Column Mobile / 3-Column Desktop Recordings Grid */}
          {filteredList.length === 0 ? (
            <SoftInset className="py-10 text-center text-sm text-[#9AA1AA]">
              Tidak ada rekaman yang cocok dengan filter saat ini.
            </SoftInset>
          ) : (
            <div className="grid grid-cols-1 gap-5 sm:grid-cols-2 lg:grid-cols-3">
              {filteredList.map((item) => (
                <SoftSurface key={item.id} className="flex flex-col justify-between gap-4 p-4">
                  {/* Real Video Thumbnail */}
                  <div>
                    <button
                      type="button"
                      onClick={() => setSelectedId(item.id)}
                      className="group relative block aspect-video w-full overflow-hidden rounded-xl bg-[#171A1D] text-left cursor-pointer focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-[#FF4D4D]"
                    >
                      {item.thumbnailDataUrl ? (
                        <img
                          src={item.thumbnailDataUrl}
                          alt={`Thumbnail ${item.filename}`}
                          referrerPolicy="no-referrer"
                          className="h-full w-full object-cover transition-transform duration-200 group-hover:scale-[1.03]"
                        />
                      ) : (
                        <div className="flex h-full w-full flex-col items-center justify-center gap-2 bg-gradient-to-br from-[#23272C] to-[#171A1D] text-[#7C848E]">
                          <Film className="h-7 w-7" />
                          <span className="font-mono-tabular text-xs">
                            {item.width}x{item.height}
                          </span>
                        </div>
                      )}
                      <div className="absolute inset-0 bg-gradient-to-t from-black/75 via-transparent to-transparent" />
                      <div className="absolute bottom-2.5 left-3 right-3 flex items-center justify-between text-xs font-semibold text-white">
                        <span className="font-mono-tabular">
                          {formatDurationMs(item.durationMs)}
                        </span>
                        <span className="flex items-center gap-1 rounded-full bg-black/55 px-2.5 py-1 text-[11px] backdrop-blur-sm">
                          <Play className="h-3 w-3 fill-current" />
                          Putar
                        </span>
                      </div>
                    </button>

                    <div className="mt-3 space-y-1">
                      <button
                        type="button"
                        onClick={() => setSelectedId(item.id)}
                        className="block w-full truncate text-left font-display text-sm font-semibold text-[#F1F3F5] hover:text-[#FF4D4D] cursor-pointer"
                      >
                        {item.filename}
                      </button>

                      {/* Unboxed Metadata (Zero-Pill Discipline) */}
                      <div className="font-mono-tabular text-xs text-[#9AA1AA]">
                        {item.width}x{item.height} · {item.actualAvgFps} FPS ·{' '}
                        {formatBytes(item.sizeBytes)}
                      </div>
                      <div className="flex items-center justify-between text-[11px] text-[#7C848E]">
                        <span>{new Date(item.createdAt).toLocaleDateString('id-ID')}</span>
                        {item.bookmarks.length > 0 ? (
                          <span className="flex items-center gap-1 text-[#CBD2D9]">
                            <Bookmark className="h-3 w-3 text-[#FF4D4D]" />
                            {item.bookmarks.length} bookmark
                          </span>
                        ) : null}
                      </div>
                    </div>
                  </div>

                  {/* Card Actions */}
                  <div className="flex items-center justify-between gap-2 border-t border-white/[0.06] pt-3">
                    <div className="flex items-center gap-1.5">
                      <button
                        type="button"
                        onClick={() => handleQuickDownload(item)}
                        title="Unduh file"
                        aria-label={`Unduh ${item.filename}`}
                        className="neu-raised-sm flex h-10 w-10 items-center justify-center rounded-xl text-[#CBD2D9] hover:text-white cursor-pointer"
                      >
                        <Download className="h-4 w-4" />
                      </button>
                      {webShareSupported ? (
                        <button
                          type="button"
                          onClick={() => void handleQuickShare(item)}
                          title="Bagikan"
                          aria-label={`Bagikan ${item.filename}`}
                          className="neu-raised-sm flex h-10 w-10 items-center justify-center rounded-xl text-[#CBD2D9] hover:text-white cursor-pointer"
                        >
                          <Share2 className="h-4 w-4" />
                        </button>
                      ) : null}
                    </div>

                    {confirmDeleteId === item.id ? (
                      <div className="flex items-center gap-1.5">
                        <button
                          type="button"
                          onClick={() => {
                            void onDeleteRecording(item.id);
                            setConfirmDeleteId(null);
                          }}
                          className="min-h-[38px] rounded-xl bg-[#E53935] px-3 text-xs font-semibold text-white cursor-pointer"
                        >
                          Hapus
                        </button>
                        <button
                          type="button"
                          onClick={() => setConfirmDeleteId(null)}
                          className="neu-raised-sm min-h-[38px] rounded-xl px-2.5 text-xs text-[#CBD2D9] cursor-pointer"
                        >
                          Batal
                        </button>
                      </div>
                    ) : (
                      <button
                        type="button"
                        onClick={() => setConfirmDeleteId(item.id)}
                        title="Hapus rekaman"
                        aria-label={`Hapus ${item.filename}`}
                        className="neu-raised-sm flex h-10 w-10 items-center justify-center rounded-xl text-[#9AA1AA] hover:text-[#FF4D4D] cursor-pointer"
                      >
                        <Trash2 className="h-4 w-4" />
                      </button>
                    )}
                  </div>
                </SoftSurface>
              ))}
            </div>
          )}
        </>
      )}
    </div>
  );
};
