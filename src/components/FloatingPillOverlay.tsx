import React, { useEffect, useRef, useState } from 'react';
import {
  Bookmark,
  EyeOff,
  Mic,
  MicOff,
  Pause,
  PictureInPicture2,
  Play,
  Square,
  X,
} from 'lucide-react';
import { formatDurationMs } from '../engine/configDefaults';
import { RecorderStatus } from '../types/recorder';

interface FloatingPillOverlayProps {
  visible: boolean;
  status: RecorderStatus;
  elapsedMs: number;
  actualFps: number;
  micEnabled: boolean;
  micMuted: boolean;
  bookmarkCount: number;
  autoDim: boolean;
  opacity: number;
  hiddenByUser: boolean;
  documentPipSupported: boolean;
  preferPip: boolean;
  onStop: () => void;
  onPauseResume: () => void;
  onToggleMicMute: () => void;
  onBookmark: () => void;
  onHideOverlay: () => void;
}

export const FloatingPillOverlay: React.FC<FloatingPillOverlayProps> = ({
  visible,
  status,
  elapsedMs,
  actualFps,
  micEnabled,
  micMuted,
  bookmarkCount,
  autoDim,
  opacity,
  hiddenByUser,
  documentPipSupported,
  preferPip,
  onStop,
  onPauseResume,
  onToggleMicMute,
  onBookmark,
  onHideOverlay,
}) => {
  const isActive = status === 'RECORDING' || status === 'PAUSED';
  const [radialOpen, setRadialOpen] = useState(false);
  const [dimmed, setDimmed] = useState(false);
  const [pos, setPos] = useState<{ x: number; y: number }>(() => ({
    x: typeof window !== 'undefined' ? Math.max(20, window.innerWidth - 260) : 24,
    y: 84,
  }));

  const draggingRef = useRef<{
    startX: number;
    startY: number;
    origX: number;
    origY: number;
    moved: boolean;
  } | null>(null);
  const idleTimerRef = useRef<number | null>(null);
  const pipWindowRef = useRef<Window | null>(null);

  // Auto-dim after 4 seconds of inactivity
  useEffect(() => {
    if (!isActive || !autoDim || radialOpen) {
      setDimmed(false);
      return;
    }
    const resetTimer = () => {
      setDimmed(false);
      if (idleTimerRef.current !== null) window.clearTimeout(idleTimerRef.current);
      idleTimerRef.current = window.setTimeout(() => {
        setDimmed(true);
      }, 4000);
    };
    resetTimer();
    return () => {
      if (idleTimerRef.current !== null) window.clearTimeout(idleTimerRef.current);
    };
  }, [isActive, autoDim, radialOpen, pos]);

  // Keep pill within viewport bounds on resize
  useEffect(() => {
    const onResize = () => {
      setPos((prev) => ({
        x: Math.min(Math.max(12, prev.x), Math.max(12, window.innerWidth - 220)),
        y: Math.min(Math.max(12, prev.y), Math.max(12, window.innerHeight - 100)),
      }));
    };
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  // Close PiP window when recording ends
  useEffect(() => {
    if (!isActive && pipWindowRef.current && !pipWindowRef.current.closed) {
      pipWindowRef.current.close();
      pipWindowRef.current = null;
    }
  }, [isActive]);

  // Update PiP DOM timer if open
  useEffect(() => {
    const win = pipWindowRef.current;
    if (!win || win.closed) return;
    const timerEl = win.document.getElementById('ndra-pip-timer');
    const stateEl = win.document.getElementById('ndra-pip-state');
    if (timerEl) timerEl.textContent = formatDurationMs(elapsedMs);
    if (stateEl) {
      stateEl.textContent = `${status === 'PAUSED' ? 'PAUSED' : 'REC'} · ${actualFps} FPS`;
    }
  }, [elapsedMs, status, actualFps]);

  const openDocumentPip = async () => {
    const docPip = (
      window as unknown as {
        documentPictureInPicture?: {
          requestWindow: (opts: { width: number; height: number }) => Promise<Window>;
        };
      }
    ).documentPictureInPicture;
    if (!docPip) return;
    try {
      const pipWin = await docPip.requestWindow({ width: 280, height: 112 });
      pipWindowRef.current = pipWin;
      pipWin.document.body.style.cssText =
        'margin:0;padding:12px;background:#262A2F;color:#F1F3F5;font-family:system-ui,sans-serif;display:flex;flex-direction:column;gap:10px;';
      pipWin.document.body.innerHTML = `
        <div style="display:flex;align-items:center;justify-content:space-between;">
          <span id="ndra-pip-state" style="font-size:12px;font-weight:700;color:#FF4D4D;">REC · ${actualFps} FPS</span>
          <span id="ndra-pip-timer" style="font-family:monospace;font-size:15px;font-weight:700;">${formatDurationMs(elapsedMs)}</span>
        </div>
        <div style="display:flex;gap:8px;">
          <button id="pip-pause" style="flex:1;padding:8px;border-radius:8px;border:1px solid rgba(255,255,255,0.1);background:#2C3137;color:#F1F3F5;cursor:pointer;">Pause/Resume</button>
          <button id="pip-bm" style="padding:8px 12px;border-radius:8px;border:1px solid rgba(255,255,255,0.1);background:#2C3137;color:#F1F3F5;cursor:pointer;">Bookmark</button>
          <button id="pip-stop" style="padding:8px 12px;border-radius:8px;border:none;background:#E53935;color:#fff;font-weight:600;cursor:pointer;">Stop</button>
        </div>
      `;
      pipWin.document.getElementById('pip-pause')?.addEventListener('click', () => onPauseResume());
      pipWin.document.getElementById('pip-bm')?.addEventListener('click', () => onBookmark());
      pipWin.document.getElementById('pip-stop')?.addEventListener('click', () => onStop());
    } catch {
      // Ignore user cancel or browser policy
    }
  };

  if (!visible || !isActive || hiddenByUser) {
    return null;
  }

  const handlePointerDown = (e: React.PointerEvent<HTMLDivElement>) => {
    if ((e.target as HTMLElement).closest('button[data-radial-action="true"]')) {
      return;
    }
    e.currentTarget.setPointerCapture(e.pointerId);
    draggingRef.current = {
      startX: e.clientX,
      startY: e.clientY,
      origX: pos.x,
      origY: pos.y,
      moved: false,
    };
    setDimmed(false);
  };

  const handlePointerMove = (e: React.PointerEvent<HTMLDivElement>) => {
    if (!draggingRef.current) return;
    const dx = e.clientX - draggingRef.current.startX;
    const dy = e.clientY - draggingRef.current.startY;
    if (Math.abs(dx) > 4 || Math.abs(dy) > 4) {
      draggingRef.current.moved = true;
    }
    const nextX = Math.min(Math.max(12, draggingRef.current.origX + dx), window.innerWidth - 220);
    const nextY = Math.min(Math.max(12, draggingRef.current.origY + dy), window.innerHeight - 80);
    setPos({ x: nextX, y: nextY });
  };

  const handlePointerUp = () => {
    if (!draggingRef.current) return;
    const wasTap = !draggingRef.current.moved;
    draggingRef.current = null;
    if (wasTap) {
      setRadialOpen((prev) => !prev);
    }
  };

  const effectiveOpacity = dimmed ? Math.max(0.35, opacity * 0.55) : opacity;

  return (
    <div
      style={{
        transform: `translate3d(${pos.x}px, ${pos.y}px, 0)`,
        opacity: effectiveOpacity,
      }}
      className="fixed left-0 top-0 z-50 touch-none select-none transition-opacity duration-200"
    >
      {/* Radial Quick Action Fan */}
      {radialOpen ? (
        <div className="mb-2.5 flex items-center gap-1.5 rounded-2xl p-1.5 neu-raised">
          <button
            type="button"
            data-radial-action="true"
            onClick={() => {
              setRadialOpen(false);
              onStop();
            }}
            title="Stop Recording"
            aria-label="Stop Recording"
            className="flex h-11 w-11 items-center justify-center rounded-xl bg-[#E53935] text-white shadow-[0_4px_12px_rgba(229,57,53,0.45)] transition-transform active:scale-95 cursor-pointer"
          >
            <Square className="h-4 w-4 fill-current" />
          </button>
          <button
            type="button"
            data-radial-action="true"
            onClick={onPauseResume}
            title={status === 'PAUSED' ? 'Resume Recording' : 'Pause Recording'}
            aria-label={status === 'PAUSED' ? 'Resume Recording' : 'Pause Recording'}
            className="flex h-11 w-11 items-center justify-center rounded-xl neu-raised-sm text-[#F1F3F5] hover:text-[#FF4D4D] transition-transform active:scale-95 cursor-pointer"
          >
            {status === 'PAUSED' ? (
              <Play className="h-4 w-4 fill-current" />
            ) : (
              <Pause className="h-4 w-4" />
            )}
          </button>
          <button
            type="button"
            data-radial-action="true"
            disabled={!micEnabled}
            onClick={onToggleMicMute}
            title={micMuted ? 'Unmute Microphone' : 'Mute Microphone'}
            aria-label={micMuted ? 'Unmute Microphone' : 'Mute Microphone'}
            className={`flex h-11 w-11 items-center justify-center rounded-xl neu-raised-sm transition-transform active:scale-95 ${
              !micEnabled
                ? 'opacity-40 cursor-not-allowed text-[#7C848E]'
                : micMuted
                  ? 'text-[#FF4D4D] cursor-pointer'
                  : 'text-[#F1F3F5] cursor-pointer'
            }`}
          >
            {micMuted || !micEnabled ? (
              <MicOff className="h-4 w-4" />
            ) : (
              <Mic className="h-4 w-4" />
            )}
          </button>
          <button
            type="button"
            data-radial-action="true"
            onClick={onBookmark}
            title="Add Bookmark"
            aria-label="Add Bookmark"
            className="relative flex h-11 w-11 items-center justify-center rounded-xl neu-raised-sm text-[#F1F3F5] hover:text-[#FF4D4D] transition-transform active:scale-95 cursor-pointer"
          >
            <Bookmark className="h-4 w-4" />
            {bookmarkCount > 0 ? (
              <span className="font-mono-tabular absolute right-1 top-1 text-[10px] font-bold text-[#FF4D4D]">
                {bookmarkCount}
              </span>
            ) : null}
          </button>
          {documentPipSupported && preferPip ? (
            <button
              type="button"
              data-radial-action="true"
              onClick={() => void openDocumentPip()}
              title="Pop out mini controller"
              aria-label="Pop out mini controller"
              className="flex h-11 w-11 items-center justify-center rounded-xl neu-raised-sm text-[#CBD2D9] hover:text-white transition-transform active:scale-95 cursor-pointer"
            >
              <PictureInPicture2 className="h-4 w-4" />
            </button>
          ) : null}
          <button
            type="button"
            data-radial-action="true"
            onClick={() => {
              setRadialOpen(false);
              onHideOverlay();
            }}
            title="Hide Floating Pill"
            aria-label="Hide Floating Pill"
            className="flex h-11 w-11 items-center justify-center rounded-xl neu-raised-sm text-[#9AA1AA] hover:text-[#F1F3F5] transition-transform active:scale-95 cursor-pointer"
          >
            <EyeOff className="h-4 w-4" />
          </button>
          <button
            type="button"
            data-radial-action="true"
            onClick={() => setRadialOpen(false)}
            title="Close Menu"
            aria-label="Close Menu"
            className="flex h-11 w-9 items-center justify-center rounded-xl text-[#7C848E] hover:text-[#F1F3F5] cursor-pointer"
          >
            <X className="h-4 w-4" />
          </button>
        </div>
      ) : null}

      {/* Compact Draggable Pill */}
      <div
        onPointerDown={handlePointerDown}
        onPointerMove={handlePointerMove}
        onPointerUp={handlePointerUp}
        role="button"
        tabIndex={0}
        onKeyDown={(e) => {
          if (e.key === 'Enter' || e.key === ' ') {
            e.preventDefault();
            setRadialOpen((p) => !p);
          }
        }}
        aria-label="Floating Recorder Controls — Drag to move or tap to open radial menu"
        className="flex min-h-[44px] cursor-grab items-center gap-3 rounded-full px-4 py-2 neu-raised active:cursor-grabbing"
      >
        <span
          className={`h-2.5 w-2.5 shrink-0 rounded-full ${
            status === 'PAUSED'
              ? 'bg-[#F59E0B]'
              : 'bg-[#FF4D4D] shadow-[0_0_10px_rgba(255,77,77,0.8)]'
          }`}
        />
        <span className="font-mono-tabular text-sm font-semibold text-[#F1F3F5]">
          {formatDurationMs(elapsedMs)}
        </span>
        <span className="text-[#5C6470]" aria-hidden="true">
          ·
        </span>
        <span className="font-mono-tabular text-xs text-[#CBD2D9]">
          {actualFps > 0 ? `${actualFps} FPS` : 'LIVE'}
        </span>
        <span className="text-[#5C6470]" aria-hidden="true">
          ·
        </span>
        {micEnabled && !micMuted ? (
          <Mic className="h-3.5 w-3.5 text-[#10B981]" />
        ) : (
          <MicOff className="h-3.5 w-3.5 text-[#7C848E]" />
        )}
      </div>
    </div>
  );
};
