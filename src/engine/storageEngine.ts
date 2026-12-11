import {
  BookmarkEntry,
  PendingRecoverySession,
  RecordingEntry,
} from '../types/recorder';

const DB_NAME = 'ndrarecorder_db';
const DB_VERSION = 1;
const STORE_RECORDINGS = 'recordings';
const STORE_RECOVERY_META = 'recovery_meta';
const STORE_RECOVERY_CHUNKS = 'recovery_chunks';

interface RecoveryChunkRecord {
  key: string;
  sessionId: string;
  index: number;
  blob: Blob;
}

function openDb(): Promise<IDBDatabase> {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, DB_VERSION);
    request.onupgradeneeded = () => {
      const db = request.result;
      if (!db.objectStoreNames.contains(STORE_RECORDINGS)) {
        const recStore = db.createObjectStore(STORE_RECORDINGS, { keyPath: 'id' });
        recStore.createIndex('createdAt', 'createdAt', { unique: false });
      }
      if (!db.objectStoreNames.contains(STORE_RECOVERY_META)) {
        db.createObjectStore(STORE_RECOVERY_META, { keyPath: 'sessionId' });
      }
      if (!db.objectStoreNames.contains(STORE_RECOVERY_CHUNKS)) {
        const chunkStore = db.createObjectStore(STORE_RECOVERY_CHUNKS, { keyPath: 'key' });
        chunkStore.createIndex('sessionId', 'sessionId', { unique: false });
      }
    };
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error ?? new Error('Failed to open IndexedDB'));
  });
}

export async function getAllRecordings(): Promise<RecordingEntry[]> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_RECORDINGS, 'readonly');
    const store = tx.objectStore(STORE_RECORDINGS);
    const req = store.getAll();
    req.onsuccess = () => {
      const items = (req.result as RecordingEntry[]) ?? [];
      items.sort((a, b) => new Date(b.createdAt).getTime() - new Date(a.createdAt).getTime());
      resolve(items);
    };
    req.onerror = () => reject(req.error ?? new Error('Failed to read recordings'));
  });
}

export async function saveRecording(entry: RecordingEntry): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_RECORDINGS, 'readwrite');
    tx.objectStore(STORE_RECORDINGS).put(entry);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Failed to save recording'));
  });
}

export async function deleteRecording(id: string): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_RECORDINGS, 'readwrite');
    tx.objectStore(STORE_RECORDINGS).delete(id);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Failed to delete recording'));
  });
}

export async function updateRecordingBookmarks(
  id: string,
  bookmarks: BookmarkEntry[]
): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_RECORDINGS, 'readwrite');
    const store = tx.objectStore(STORE_RECORDINGS);
    const getReq = store.get(id);
    getReq.onsuccess = () => {
      const existing = getReq.result as RecordingEntry | undefined;
      if (existing) {
        store.put({ ...existing, bookmarks });
      }
    };
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Failed to update bookmarks'));
  });
}

export async function initRecoverySession(meta: PendingRecoverySession): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_RECOVERY_META, 'readwrite');
    tx.objectStore(STORE_RECOVERY_META).put(meta);
    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Failed to initialize recovery session'));
  });
}

export async function appendRecoveryChunk(
  sessionId: string,
  index: number,
  blob: Blob,
  bookmarks: BookmarkEntry[]
): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction([STORE_RECOVERY_CHUNKS, STORE_RECOVERY_META], 'readwrite');
    const chunkRecord: RecoveryChunkRecord = {
      key: `${sessionId}_${String(index).padStart(6, '0')}`,
      sessionId,
      index,
      blob,
    };
    tx.objectStore(STORE_RECOVERY_CHUNKS).put(chunkRecord);

    const metaStore = tx.objectStore(STORE_RECOVERY_META);
    const metaReq = metaStore.get(sessionId);
    metaReq.onsuccess = () => {
      const meta = metaReq.result as PendingRecoverySession | undefined;
      if (meta) {
        metaStore.put({
          ...meta,
          lastUpdatedAt: new Date().toISOString(),
          chunkCount: index + 1,
          totalBytes: meta.totalBytes + blob.size,
          bookmarks,
        });
      }
    };

    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Failed to append recovery chunk'));
  });
}

export async function getPendingRecoverySessions(): Promise<PendingRecoverySession[]> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(STORE_RECOVERY_META, 'readonly');
    const req = tx.objectStore(STORE_RECOVERY_META).getAll();
    req.onsuccess = () => {
      const list = (req.result as PendingRecoverySession[]) ?? [];
      resolve(list.filter((item) => item.chunkCount > 0 && item.totalBytes > 0));
    };
    req.onerror = () => reject(req.error ?? new Error('Failed to list recovery sessions'));
  });
}

export async function clearRecoverySession(sessionId: string): Promise<void> {
  const db = await openDb();
  return new Promise((resolve, reject) => {
    const tx = db.transaction([STORE_RECOVERY_META, STORE_RECOVERY_CHUNKS], 'readwrite');
    tx.objectStore(STORE_RECOVERY_META).delete(sessionId);

    const chunkStore = tx.objectStore(STORE_RECOVERY_CHUNKS);
    const idx = chunkStore.index('sessionId');
    const cursorReq = idx.openCursor(IDBKeyRange.only(sessionId));
    cursorReq.onsuccess = () => {
      const cursor = cursorReq.result;
      if (cursor) {
        cursor.delete();
        cursor.continue();
      }
    };

    tx.oncomplete = () => resolve();
    tx.onerror = () => reject(tx.error ?? new Error('Failed to clear recovery session'));
  });
}

export async function recoverSessionToRecording(
  session: PendingRecoverySession
): Promise<RecordingEntry | null> {
  const db = await openDb();
  const chunks = await new Promise<RecoveryChunkRecord[]>((resolve, reject) => {
    const tx = db.transaction(STORE_RECOVERY_CHUNKS, 'readonly');
    const idx = tx.objectStore(STORE_RECOVERY_CHUNKS).index('sessionId');
    const req = idx.getAll(IDBKeyRange.only(session.sessionId));
    req.onsuccess = () => resolve((req.result as RecoveryChunkRecord[]) ?? []);
    req.onerror = () => reject(req.error ?? new Error('Failed to read recovery chunks'));
  });

  if (chunks.length === 0) {
    await clearRecoverySession(session.sessionId);
    return null;
  }

  chunks.sort((a, b) => a.index - b.index);
  const combinedBlob = new Blob(
    chunks.map((c) => c.blob),
    { type: session.mimeType }
  );

  const estimatedDurationMs = Math.max(
    1000,
    new Date(session.lastUpdatedAt).getTime() - new Date(session.startedAt).getTime()
  );

  const probed = await extractThumbnailAndMediaMeta(
    combinedBlob,
    session.width,
    session.height,
    estimatedDurationMs
  );

  const recoveredEntry: RecordingEntry = {
    id: session.sessionId,
    filename: session.filename.replace(/(\.\w+)$/, '_RECOVERED$1'),
    blob: combinedBlob,
    thumbnailDataUrl: probed.thumbnailDataUrl,
    mimeType: session.mimeType,
    extension: session.extension,
    codecLabel: session.codecLabel,
    width: probed.width,
    height: probed.height,
    targetFps: session.targetFps,
    actualAvgFps: session.targetFps,
    droppedFrames: 0,
    bitrateBps: session.bitrateBps,
    durationMs: probed.durationMs,
    sizeBytes: combinedBlob.size,
    hasInternalAudio: session.hasInternalAudio,
    hasMicAudio: session.hasMicAudio,
    sampleRate: session.sampleRate,
    createdAt: session.startedAt,
    bookmarks: session.bookmarks ?? [],
  };

  await saveRecording(recoveredEntry);
  await clearRecoverySession(session.sessionId);
  return recoveredEntry;
}

export async function extractThumbnailAndMediaMeta(
  blob: Blob,
  fallbackWidth: number,
  fallbackHeight: number,
  fallbackDurationMs: number
): Promise<{
  thumbnailDataUrl: string | null;
  width: number;
  height: number;
  durationMs: number;
}> {
  if (typeof document === 'undefined' || blob.size === 0) {
    return {
      thumbnailDataUrl: null,
      width: fallbackWidth,
      height: fallbackHeight,
      durationMs: fallbackDurationMs,
    };
  }

  return new Promise((resolve) => {
    const video = document.createElement('video');
    video.preload = 'metadata';
    video.muted = true;
    video.playsInline = true;
    const url = URL.createObjectURL(blob);
    let settled = false;

    const cleanup = () => {
      URL.revokeObjectURL(url);
      video.removeAttribute('src');
      video.load();
    };

    const finish = (thumb: string | null) => {
      if (settled) return;
      settled = true;
      const w = video.videoWidth > 0 ? video.videoWidth : fallbackWidth;
      const h = video.videoHeight > 0 ? video.videoHeight : fallbackHeight;
      const rawDur =
        Number.isFinite(video.duration) && video.duration > 0
          ? Math.round(video.duration * 1000)
          : fallbackDurationMs;
      cleanup();
      resolve({
        thumbnailDataUrl: thumb,
        width: w,
        height: h,
        durationMs: Math.max(fallbackDurationMs, rawDur > 0 ? rawDur : fallbackDurationMs),
      });
    };

    const timer = window.setTimeout(() => finish(null), 3500);

    video.onloadeddata = () => {
      const targetSeek =
        Number.isFinite(video.duration) && video.duration > 1.2
          ? Math.min(video.duration * 0.15, 2.0)
          : 0.1;
      try {
        video.currentTime = targetSeek;
      } catch {
        captureFrame();
      }
    };

    const captureFrame = () => {
      window.clearTimeout(timer);
      try {
        const vw = video.videoWidth || fallbackWidth || 1280;
        const vh = video.videoHeight || fallbackHeight || 720;
        const targetW = Math.min(480, vw);
        const targetH = Math.max(180, Math.round((targetW / vw) * vh));
        const canvas = document.createElement('canvas');
        canvas.width = targetW;
        canvas.height = targetH;
        const ctx = canvas.getContext('2d');
        if (!ctx) {
          finish(null);
          return;
        }
        ctx.drawImage(video, 0, 0, targetW, targetH);
        const dataUrl = canvas.toDataURL('image/jpeg', 0.8);
        finish(dataUrl);
      } catch {
        finish(null);
      }
    };

    video.onseeked = captureFrame;
    video.onerror = () => {
      window.clearTimeout(timer);
      finish(null);
    };

    video.src = url;
  });
}

export async function exportTrimmedClipSegment(
  entry: RecordingEntry,
  startMs: number,
  endMs: number,
  onProgress: (percent: number) => void
): Promise<Blob> {
  return new Promise((resolve, reject) => {
    const video = document.createElement('video');
    const url = URL.createObjectURL(entry.blob);
    video.src = url;
    video.playsInline = true;
    video.muted = false;

    const cleanup = () => {
      URL.revokeObjectURL(url);
      video.removeAttribute('src');
    };

    video.onerror = () => {
      cleanup();
      reject(new Error('Gagal memuat sumber video untuk trimming.'));
    };

    video.onloadedmetadata = () => {
      const streamFn =
        (video as HTMLVideoElement & { captureStream?: () => MediaStream }).captureStream ||
        (video as HTMLVideoElement & { mozCaptureStream?: () => MediaStream }).mozCaptureStream;
      if (!streamFn) {
        cleanup();
        reject(new Error('Browser ini tidak mendukung captureStream untuk trim video.'));
        return;
      }

      const safeStart = Math.max(0, startMs / 1000);
      const safeEnd = Math.min(
        Number.isFinite(video.duration) ? video.duration : entry.durationMs / 1000,
        endMs / 1000
      );

      if (safeEnd - safeStart < 0.4) {
        cleanup();
        reject(new Error('Durasi segmen trim minimal 0.4 detik.'));
        return;
      }

      const chunks: Blob[] = [];
      let recorder: MediaRecorder;
      let progressTimer = 0;

      const startCapture = () => {
        try {
          const capturedStream = streamFn.call(video);
          const mime = MediaRecorder.isTypeSupported(entry.mimeType)
            ? entry.mimeType
            : 'video/webm';
          recorder = new MediaRecorder(capturedStream, {
            mimeType: mime,
            videoBitsPerSecond: entry.bitrateBps,
          });
          recorder.ondataavailable = (ev) => {
            if (ev.data.size > 0) chunks.push(ev.data);
          };
          recorder.onstop = () => {
            window.clearInterval(progressTimer);
            cleanup();
            resolve(new Blob(chunks, { type: mime }));
          };
          recorder.onerror = () => {
            window.clearInterval(progressTimer);
            cleanup();
            reject(new Error('Encoder trim gagal saat memproses segmen.'));
          };

          recorder.start(500);
          void video.play();

          progressTimer = window.setInterval(() => {
            const pct = Math.min(
              99,
              Math.max(0, ((video.currentTime - safeStart) / (safeEnd - safeStart)) * 100)
            );
            onProgress(Math.round(pct));
            if (video.currentTime >= safeEnd || video.ended) {
              video.pause();
              if (recorder.state === 'recording') {
                recorder.stop();
              }
            }
          }, 120);
        } catch (err) {
          cleanup();
          reject(err instanceof Error ? err : new Error('Gagal memulai proses trim.'));
        }
      };

      video.onseeked = () => {
        video.onseeked = null;
        startCapture();
      };
      video.currentTime = safeStart;
    };
  });
}
