import { useCallback, useEffect, useRef, useState } from 'react';
import {
  AppErrorInfo,
  AudioMeterState,
  BookmarkEntry,
  DeviceCapabilities,
  PendingRecoverySession,
  PerformanceSnapshot,
  RecorderConfig,
  RecorderStatus,
  RecordingEntry,
  SmartPresetId,
} from '../types/recorder';
import { AudioMixerEngine } from './audioMixer';
import {
  buildRecordingFilename,
  computeRecommendedBitrateMbps,
  getPresetTargetSpec,
  loadSavedConfig,
  resolveTargetDimensions,
  saveConfig,
} from './configDefaults';
import {
  detectDeviceCapabilities,
  readStorageQuota,
  selectRecorderCodec,
} from './deviceCapabilities';
import {
  appendRecoveryChunk,
  clearRecoverySession,
  deleteRecording,
  extractThumbnailAndMediaMeta,
  getAllRecordings,
  getPendingRecoverySessions,
  initRecoverySession,
  recoverSessionToRecording,
  saveRecording,
  updateRecordingBookmarks,
} from './storageEngine';

const EMPTY_METER: AudioMeterState = {
  internalRmsDb: -60,
  micRmsDb: -60,
  masterPeakDb: -60,
  limiterEngaged: false,
  internalTrackActive: false,
  micTrackActive: false,
};

export function useRecorderController() {
  const [config, setConfig] = useState<RecorderConfig>(() => loadSavedConfig());
  const [status, setStatus] = useState<RecorderStatus>('IDLE');
  const [capabilities, setCapabilities] = useState<DeviceCapabilities | null>(null);
  const [recordings, setRecordings] = useState<RecordingEntry[]>([]);
  const [recoverySessions, setRecoverySessions] = useState<PendingRecoverySession[]>([]);
  const [elapsedMs, setElapsedMs] = useState(0);
  const [bookmarks, setBookmarks] = useState<BookmarkEntry[]>([]);
  const [audioMeter, setAudioMeter] = useState<AudioMeterState>(EMPTY_METER);
  const [isMicTesting, setIsMicTesting] = useState(false);
  const [activeError, setActiveError] = useState<AppErrorInfo | null>(null);
  const [noticeMessage, setNoticeMessage] = useState<string | null>(null);
  const [previewStream, setPreviewStream] = useState<MediaStream | null>(null);
  const [performance, setPerformance] = useState<PerformanceSnapshot>({
    targetFps: config.fps,
    actualFps: 0,
    droppedFrames: 0,
    totalFrames: 0,
    droppedRatioPercent: 0,
    encodingStatus: 'Standby',
    thermalAlertActive: false,
    thermalMessage: null,
  });

  // Mutable engine references
  const configRef = useRef(config);
  configRef.current = config;
  const performanceRef = useRef(performance);
  performanceRef.current = performance;

  const mixerRef = useRef<AudioMixerEngine>(new AudioMixerEngine());
  const mediaRecorderRef = useRef<MediaRecorder | null>(null);
  const displayStreamRef = useRef<MediaStream | null>(null);
  const micStreamRef = useRef<MediaStream | null>(null);
  const testMicStreamRef = useRef<MediaStream | null>(null);
  const chunksRef = useRef<Blob[]>([]);
  const sessionIdRef = useRef<string>('');
  const chunkIndexRef = useRef<number>(0);
  const activeFilenameRef = useRef<string>('');
  const activeCodecLabelRef = useRef<string>('');
  const activeMimeTypeRef = useRef<string>('video/webm');
  const activeExtRef = useRef<'mp4' | 'webm'>('webm');
  const activeDimensionsRef = useRef<{ width: number; height: number }>({ width: 1920, height: 1080 });
  const activeBitrateRef = useRef<number>(16_000_000);
  const hasInternalAudioRef = useRef<boolean>(false);
  const hasMicAudioRef = useRef<boolean>(false);
  const bookmarksRef = useRef<BookmarkEntry[]>([]);
  const startedAtIsoRef = useRef<string>('');

  // Monotonic timing state (excludes paused duration)
  const recordStartPerfRef = useRef<number>(0);
  const pauseStartedPerfRef = useRef<number | null>(null);
  const accumulatedPausedMsRef = useRef<number>(0);
  const timerIntervalRef = useRef<number | null>(null);
  const meterRafRef = useRef<number | null>(null);
  const frameProbeVideoRef = useRef<HTMLVideoElement | null>(null);
  const thermalDismissedRef = useRef<boolean>(false);
  const statusRef = useRef<RecorderStatus>('IDLE');
  statusRef.current = status;

  const triggerHaptic = useCallback(() => {
    if (configRef.current.hapticFeedback && typeof navigator.vibrate === 'function') {
      try {
        navigator.vibrate(14);
      } catch {
        // Ignore on unsupported devices
      }
    }
  }, []);

  const refreshCapabilities = useCallback(async () => {
    const caps = await detectDeviceCapabilities(configRef.current.preferHardwareEncoder);
    setCapabilities(caps);
  }, []);

  const refreshRecordings = useCallback(async () => {
    try {
      const [items, pending, quota] = await Promise.all([
        getAllRecordings(),
        getPendingRecoverySessions(),
        readStorageQuota(),
      ]);
      setRecordings(items);
      setRecoverySessions(pending);
      setCapabilities((prev) => (prev ? { ...prev, storage: quota } : prev));
    } catch {
      // Non-fatal IndexedDB read issue
    }
  }, []);

  useEffect(() => {
    void refreshCapabilities();
    void refreshRecordings();
    return () => {
      mixerRef.current.dispose();
    };
  }, [refreshCapabilities, refreshRecordings]);

  const updateConfig = useCallback((patch: Partial<RecorderConfig>) => {
    setConfig((prev) => {
      const next = { ...prev, ...patch };
      saveConfig(next);
      return next;
    });
    if (patch.internalAudioGain !== undefined) {
      mixerRef.current.setInternalGain(patch.internalAudioGain);
    }
    if (patch.micGain !== undefined) {
      mixerRef.current.setMicGain(patch.micGain);
    }
    if (patch.micMuted !== undefined) {
      mixerRef.current.setMicMuted(patch.micMuted);
    }
    if (patch.softClipEnabled !== undefined) {
      mixerRef.current.setSoftClipEnabled(patch.softClipEnabled);
    }
  }, []);

  const applySmartPreset = useCallback(
    (presetId: SmartPresetId) => {
      triggerHaptic();
      const spec = getPresetTargetSpec(presetId);
      const recommendedBitrate = computeRecommendedBitrateMbps(
        spec.resolution,
        spec.fps,
        configRef.current.codecPreference
      );
      updateConfig({
        preset: presetId,
        resolution: spec.resolution,
        fps: spec.fps,
        bitrateMbps: recommendedBitrate,
      });
    },
    [triggerHaptic, updateConfig]
  );

  // Audio meter loop while recording or mic testing
  const startMeterLoop = useCallback(() => {
    if (meterRafRef.current !== null) {
      window.cancelAnimationFrame(meterRafRef.current);
    }
    let lastUiUpdate = 0;
    const tick = (now: number) => {
      if (now - lastUiUpdate >= 60) {
        lastUiUpdate = now;
        setAudioMeter(mixerRef.current.sampleMeters());
      }
      meterRafRef.current = window.requestAnimationFrame(tick);
    };
    meterRafRef.current = window.requestAnimationFrame(tick);
  }, []);

  const stopMeterLoop = useCallback(() => {
    if (meterRafRef.current !== null) {
      window.cancelAnimationFrame(meterRafRef.current);
      meterRafRef.current = null;
    }
    setAudioMeter(EMPTY_METER);
  }, []);

  const stopMicTest = useCallback(() => {
    if (testMicStreamRef.current) {
      testMicStreamRef.current.getTracks().forEach((t) => t.stop());
      testMicStreamRef.current = null;
    }
    if (statusRef.current === 'IDLE' || statusRef.current === 'COMPLETED' || statusRef.current === 'ERROR') {
      mixerRef.current.dispose();
      stopMeterLoop();
    }
    setIsMicTesting(false);
  }, [stopMeterLoop]);

  const toggleMicTest = useCallback(async () => {
    triggerHaptic();
    if (isMicTesting) {
      stopMicTest();
      return;
    }
    if (statusRef.current !== 'IDLE' && statusRef.current !== 'COMPLETED' && statusRef.current !== 'ERROR') {
      return;
    }
    try {
      const micStream = await navigator.mediaDevices.getUserMedia({
        audio: {
          sampleRate: configRef.current.sampleRate,
          echoCancellation: true,
          noiseSuppression: true,
          autoGainControl: false,
        },
        video: false,
      });
      testMicStreamRef.current = micStream;
      await mixerRef.current.initialize({
        sampleRate: configRef.current.sampleRate,
        displayStream: null,
        micStream,
        internalGain: configRef.current.internalAudioGain,
        micGain: configRef.current.micGain,
        micMuted: configRef.current.micMuted,
        softClipEnabled: configRef.current.softClipEnabled,
      });
      setIsMicTesting(true);
      startMeterLoop();
    } catch (err) {
      setActiveError({
        code: 'MIC_PERMISSION_DENIED',
        title: 'Izin Mikrofon Ditolak',
        message: 'Tidak dapat mengakses mikrofon untuk pengujian level audio.',
        technicalDetail: err instanceof Error ? err.message : String(err),
        recoveryAction: 'Izinkan akses mikrofon di browser atau rekam tanpa mikrofon.',
      });
    }
  }, [isMicTesting, startMeterLoop, stopMicTest, triggerHaptic]);

  const computeCurrentElapsedMs = useCallback(() => {
    if (recordStartPerfRef.current === 0) return 0;
    const now = window.performance.now();
    const currentPauseExtra =
      pauseStartedPerfRef.current !== null ? now - pauseStartedPerfRef.current : 0;
    return Math.max(0, Math.round(now - recordStartPerfRef.current - accumulatedPausedMsRef.current - currentPauseExtra));
  }, []);

  const cleanupActiveCaptureResources = useCallback(() => {
    if (timerIntervalRef.current !== null) {
      window.clearInterval(timerIntervalRef.current);
      timerIntervalRef.current = null;
    }
    stopMeterLoop();

    if (frameProbeVideoRef.current) {
      frameProbeVideoRef.current.pause();
      frameProbeVideoRef.current.srcObject = null;
      frameProbeVideoRef.current = null;
    }

    displayStreamRef.current?.getTracks().forEach((t) => t.stop());
    displayStreamRef.current = null;

    micStreamRef.current?.getTracks().forEach((t) => t.stop());
    micStreamRef.current = null;

    mixerRef.current.dispose();
    setPreviewStream(null);
  }, [stopMeterLoop]);

  const finalizeRecording = useCallback(async () => {
    setStatus('FINALIZING');
    setPerformance((p) => ({ ...p, encodingStatus: 'Finalizing container' }));

    const rawChunks = chunksRef.current;
    const finalElapsedMs = Math.max(500, computeCurrentElapsedMs());
    const mimeType = activeMimeTypeRef.current;
    const sessionId = sessionIdRef.current;

    cleanupActiveCaptureResources();

    if (rawChunks.length === 0) {
      await clearRecoverySession(sessionId).catch(() => {});
      setStatus('ERROR');
      setActiveError({
        code: 'EMPTY_CAPTURE',
        title: 'Rekaman Kosong',
        message: 'Tidak ada data video yang terekam sebelum sesi dihentikan.',
        technicalDetail: 'MediaRecorder produced 0 bytes across 0 chunks.',
        recoveryAction: 'Mulai ulang perekaman dan biarkan berjalan minimal 1 detik.',
      });
      return;
    }

    try {
      const blob = new Blob(rawChunks, { type: mimeType });
      const probed = await extractThumbnailAndMediaMeta(
        blob,
        activeDimensionsRef.current.width,
        activeDimensionsRef.current.height,
        finalElapsedMs
      );

      const finalDurationMs = Math.max(finalElapsedMs, probed.durationMs);
      const measuredPerf = performanceRef.current;
      const entry: RecordingEntry = {
        id: sessionId,
        filename: activeFilenameRef.current,
        blob,
        thumbnailDataUrl: probed.thumbnailDataUrl,
        mimeType,
        extension: activeExtRef.current,
        codecLabel: activeCodecLabelRef.current,
        width: probed.width,
        height: probed.height,
        targetFps: configRef.current.fps,
        actualAvgFps:
          measuredPerf.actualFps > 0
            ? measuredPerf.actualFps
            : Math.min(configRef.current.fps, capabilities?.measuredRefreshHz ?? 60),
        droppedFrames: measuredPerf.droppedFrames,
        bitrateBps: activeBitrateRef.current,
        durationMs: finalDurationMs,
        sizeBytes: blob.size,
        hasInternalAudio: hasInternalAudioRef.current,
        hasMicAudio: hasMicAudioRef.current,
        sampleRate: configRef.current.sampleRate,
        createdAt: startedAtIsoRef.current,
        bookmarks: [...bookmarksRef.current],
      };

      await saveRecording(entry);
      await clearRecoverySession(sessionId).catch(() => {});
      await refreshRecordings();

      chunksRef.current = [];
      setStatus('COMPLETED');
      setNoticeMessage(`Rekaman ${entry.filename} berhasil disimpan ke Gallery.`);
      setPerformance((p) => ({ ...p, encodingStatus: 'Saved to Gallery' }));
    } catch (err) {
      setStatus('ERROR');
      setActiveError({
        code: 'FINALIZE_FAILED',
        title: 'Gagal Menyimpan Rekaman',
        message: 'Data video terekam tetapi gagal difinalisasi ke penyimpanan lokal.',
        technicalDetail: err instanceof Error ? err.message : String(err),
        recoveryAction: 'Periksa kapasitas penyimpanan browser atau muat ulang halaman untuk pemulihan.',
      });
    }
  }, [
    capabilities?.measuredRefreshHz,
    cleanupActiveCaptureResources,
    computeCurrentElapsedMs,
    refreshRecordings,
  ]);

  const stopRecording = useCallback(() => {
    triggerHaptic();
    const rec = mediaRecorderRef.current;
    if (!rec || (statusRef.current !== 'RECORDING' && statusRef.current !== 'PAUSED')) {
      return;
    }
    setStatus('STOPPING');
    setPerformance((p) => ({ ...p, encodingStatus: 'Flushing encoder' }));
    if (pauseStartedPerfRef.current !== null) {
      accumulatedPausedMsRef.current += window.performance.now() - pauseStartedPerfRef.current;
      pauseStartedPerfRef.current = null;
    }
    try {
      if (rec.state !== 'inactive') {
        rec.stop();
      } else {
        void finalizeRecording();
      }
    } catch {
      void finalizeRecording();
    }
  }, [finalizeRecording, triggerHaptic]);

  const pauseRecording = useCallback(() => {
    triggerHaptic();
    const rec = mediaRecorderRef.current;
    if (!rec || rec.state !== 'recording') return;
    try {
      rec.pause();
      pauseStartedPerfRef.current = window.performance.now();
      setStatus('PAUSED');
      setPerformance((p) => ({ ...p, encodingStatus: 'Paused (timeline frozen)' }));
    } catch (err) {
      setNoticeMessage(
        `Pause tidak didukung pada codec ini: ${err instanceof Error ? err.message : 'Unknown error'}`
      );
    }
  }, [triggerHaptic]);

  const resumeRecording = useCallback(() => {
    triggerHaptic();
    const rec = mediaRecorderRef.current;
    if (!rec || rec.state !== 'paused') return;
    try {
      if (pauseStartedPerfRef.current !== null) {
        accumulatedPausedMsRef.current += window.performance.now() - pauseStartedPerfRef.current;
        pauseStartedPerfRef.current = null;
      }
      rec.resume();
      setStatus('RECORDING');
      setPerformance((p) => ({ ...p, encodingStatus: 'Encoding active' }));
    } catch (err) {
      setNoticeMessage(
        `Gagal melanjutkan rekaman: ${err instanceof Error ? err.message : 'Unknown error'}`
      );
    }
  }, [triggerHaptic]);

  const addBookmark = useCallback(
    (customLabel?: string) => {
      triggerHaptic();
      if (statusRef.current !== 'RECORDING' && statusRef.current !== 'PAUSED') return;
      const relMs = computeCurrentElapsedMs();
      const index = bookmarksRef.current.length + 1;
      const entry: BookmarkEntry = {
        id: `bm_${Date.now()}_${index}`,
        relativeMs: relMs,
        wallClockIso: new Date().toISOString(),
        label: customLabel?.trim() || `Highlight ${index}`,
      };
      const next = [...bookmarksRef.current, entry];
      bookmarksRef.current = next;
      setBookmarks(next);
      setNoticeMessage(`Bookmark "${entry.label}" disimpan.`);
    },
    [computeCurrentElapsedMs, triggerHaptic]
  );

  const startRecording = useCallback(async () => {
    triggerHaptic();
    if (
      statusRef.current !== 'IDLE' &&
      statusRef.current !== 'COMPLETED' &&
      statusRef.current !== 'ERROR'
    ) {
      return;
    }

    stopMicTest();
    setActiveError(null);
    setNoticeMessage(null);
    thermalDismissedRef.current = false;

    const caps = capabilities ?? (await detectDeviceCapabilities(configRef.current.preferHardwareEncoder));
    if (!capabilities) setCapabilities(caps);

    if (!caps.displayCaptureSupported) {
      setStatus('ERROR');
      setActiveError({
        code: 'DISPLAY_CAPTURE_UNSUPPORTED',
        title: 'Screen Capture Tidak Didukung',
        message: 'Browser atau konteks saat ini tidak mendukung API getDisplayMedia.',
        technicalDetail: 'navigator.mediaDevices.getDisplayMedia is undefined.',
        recoveryAction: 'Gunakan Chrome, Edge, atau Firefox versi terbaru melalui HTTPS.',
      });
      return;
    }

    // Check low storage threshold
    if (
      caps.storage.supported &&
      caps.storage.availableBytes < configRef.current.storageWarningThresholdMb * 1024 * 1024
    ) {
      setNoticeMessage(
        'Peringatan: Ruang penyimpanan browser hampir penuh. Pertimbangkan mengekspor dan menghapus video lama.'
      );
    }

    setStatus('REQUESTING_PERMISSION');

    const dims = resolveTargetDimensions(
      configRef.current.resolution,
      configRef.current.orientation,
      caps.screenWidth,
      caps.screenHeight,
      caps.devicePixelRatio
    );

    let displayStream: MediaStream;
    try {
      displayStream = await navigator.mediaDevices.getDisplayMedia({
        video: {
          width: { ideal: dims.width },
          height: { ideal: dims.height },
          frameRate: { ideal: configRef.current.fps, max: configRef.current.fps },
        },
        audio: configRef.current.internalAudioEnabled
          ? {
              sampleRate: configRef.current.sampleRate,
              echoCancellation: false,
              noiseSuppression: false,
              autoGainControl: false,
            }
          : false,
      });
    } catch (err) {
      setStatus('IDLE');
      const isDenied =
        err instanceof DOMException &&
        (err.name === 'NotAllowedError' || err.name === 'AbortError');
      if (!isDenied) {
        setActiveError({
          code: 'DISPLAY_PERMISSION_FAILED',
          title: 'Gagal Memulai Screen Capture',
          message: 'Permintaan izin perekaman layar gagal atau dibatalkan.',
          technicalDetail: err instanceof Error ? err.message : String(err),
          recoveryAction: 'Klik Record dan pilih layar, jendela, atau tab yang ingin direkam.',
        });
      } else {
        setNoticeMessage('Permintaan izin perekaman layar dibatalkan.');
      }
      return;
    }

    let micStream: MediaStream | null = null;
    if (configRef.current.micEnabled) {
      try {
        micStream = await navigator.mediaDevices.getUserMedia({
          audio: {
            sampleRate: configRef.current.sampleRate,
            echoCancellation: true,
            noiseSuppression: true,
            autoGainControl: false,
          },
          video: false,
        });
      } catch {
        setNoticeMessage(
          'Izin mikrofon ditolak; rekaman tetap berjalan tanpa jalur mikrofon.'
        );
      }
    }

    setStatus('PREPARING');
    displayStreamRef.current = displayStream;
    micStreamRef.current = micStream;

    const videoTrack = displayStream.getVideoTracks()[0];
    if (!videoTrack) {
      cleanupActiveCaptureResources();
      setStatus('ERROR');
      setActiveError({
        code: 'NO_VIDEO_TRACK',
        title: 'Track Video Tidak Ditemukan',
        message: 'Stream layar tidak memiliki track video aktif.',
        technicalDetail: 'displayStream.getVideoTracks() returned empty.',
        recoveryAction: 'Ulangi pemilihan layar atau jendela target.',
      });
      return;
    }

    const trackSettings = videoTrack.getSettings();
    const actualW = trackSettings.width || dims.width;
    const actualH = trackSettings.height || dims.height;
    activeDimensionsRef.current = { width: actualW, height: actualH };

    const internalTracks = displayStream.getAudioTracks();
    hasInternalAudioRef.current = internalTracks.length > 0;
    hasMicAudioRef.current = Boolean(micStream && micStream.getAudioTracks().length > 0);

    if (configRef.current.internalAudioEnabled && internalTracks.length === 0) {
      setNoticeMessage(
        'Audio internal tidak disertakan oleh browser/sumber. Pastikan mencentang "Share tab/system audio" jika tersedia.'
      );
    }

    // Initialize Audio DSP Mixer
    let mixedAudioStream: MediaStream | null = null;
    try {
      mixedAudioStream = await mixerRef.current.initialize({
        sampleRate: configRef.current.sampleRate,
        displayStream,
        micStream,
        internalGain: configRef.current.internalAudioGain,
        micGain: configRef.current.micGain,
        micMuted: configRef.current.micMuted,
        softClipEnabled: configRef.current.softClipEnabled,
      });
    } catch {
      mixedAudioStream = null;
    }

    // Combine Video + Mixed Audio into single output MediaStream
    const composedTracks: MediaStreamTrack[] = [videoTrack];
    if (mixedAudioStream) {
      mixedAudioStream.getAudioTracks().forEach((t) => composedTracks.push(t));
    }
    const composedStream = new MediaStream(composedTracks);
    setPreviewStream(composedStream);

    const selectedCodec = selectRecorderCodec(caps.codecs, configRef.current.codecPreference);
    const mimeType = selectedCodec?.mimeType ?? 'video/webm';
    const ext = selectedCodec?.extension ?? 'webm';
    const codecLabel = selectedCodec?.label ?? 'WebM Default';
    const bitrateBps = configRef.current.bitrateMbps * 1_000_000;

    activeMimeTypeRef.current = mimeType;
    activeExtRef.current = ext;
    activeCodecLabelRef.current = codecLabel;
    activeBitrateRef.current = bitrateBps;

    const nowDate = new Date();
    const filename = buildRecordingFilename(configRef.current.filePrefix, ext, nowDate);
    const sessionId = `rec_${nowDate.getTime()}_${Math.random().toString(36).slice(2, 7)}`;

    sessionIdRef.current = sessionId;
    activeFilenameRef.current = filename;
    startedAtIsoRef.current = nowDate.toISOString();
    chunksRef.current = [];
    chunkIndexRef.current = 0;
    bookmarksRef.current = [];
    setBookmarks([]);
    setElapsedMs(0);

    await initRecoverySession({
      sessionId,
      filename,
      mimeType,
      extension: ext,
      codecLabel,
      width: actualW,
      height: actualH,
      targetFps: configRef.current.fps,
      bitrateBps,
      startedAt: startedAtIsoRef.current,
      lastUpdatedAt: startedAtIsoRef.current,
      chunkCount: 0,
      totalBytes: 0,
      hasInternalAudio: hasInternalAudioRef.current,
      hasMicAudio: hasMicAudioRef.current,
      sampleRate: configRef.current.sampleRate,
      bookmarks: [],
    }).catch(() => {});

    let recorder: MediaRecorder;
    try {
      recorder = new MediaRecorder(composedStream, {
        mimeType,
        videoBitsPerSecond: bitrateBps,
        audioBitsPerSecond: 192_000,
      });
    } catch (err) {
      cleanupActiveCaptureResources();
      setStatus('ERROR');
      setActiveError({
        code: 'ENCODER_INIT_FAILED',
        title: 'Inisialisasi Encoder Gagal',
        message: 'Browser gagal menginisialisasi MediaRecorder dengan konfigurasi ini.',
        technicalDetail: err instanceof Error ? err.message : String(err),
        recoveryAction: 'Coba turunkan resolusi/bitrate atau ubah preferensi codec di Settings.',
      });
      return;
    }

    mediaRecorderRef.current = recorder;

    recorder.ondataavailable = (event) => {
      if (event.data && event.data.size > 0) {
        chunksRef.current.push(event.data);
        const idx = chunkIndexRef.current++;
        void appendRecoveryChunk(
          sessionId,
          idx,
          event.data,
          bookmarksRef.current
        ).catch(() => {});
      }
    };

    recorder.onerror = () => {
      setNoticeMessage('Terjadi error pada muxer/encoder saat merekam. Mencoba finalisasi data...');
      stopRecording();
    };

    recorder.onstop = () => {
      void finalizeRecording();
    };

    // Handle user clicking browser's native "Stop sharing" button
    videoTrack.onended = () => {
      if (statusRef.current === 'RECORDING' || statusRef.current === 'PAUSED') {
        stopRecording();
      }
    };

    // Keep video recording running if external microphone disconnects mid-session
    const micTrack = micStream?.getAudioTracks()[0];
    if (micTrack) {
      micTrack.onended = () => {
        if (statusRef.current === 'RECORDING' || statusRef.current === 'PAUSED') {
          setNoticeMessage('Mikrofon terputus; perekaman layar tetap dilanjutkan.');
        }
      };
    }

    // Real frame-rate & frame-drop probe via requestVideoFrameCallback
    const probeVideo = document.createElement('video');
    probeVideo.muted = true;
    probeVideo.playsInline = true;
    probeVideo.srcObject = displayStream;
    frameProbeVideoRef.current = probeVideo;

    let totalMeasuredFrames = 0;
    let droppedEstimated = 0;
    let windowFrames = 0;
    let windowStartPerf = window.performance.now();
    let lastFrameMediaTime = 0;
    const expectedFramePeriodSec = 1 / configRef.current.fps;

    const rVFC = (
      probeVideo as HTMLVideoElement & {
        requestVideoFrameCallback?: (
          cb: (now: number, metadata: { mediaTime: number; presentedFrames: number }) => void
        ) => number;
      }
    ).requestVideoFrameCallback;

    if (typeof rVFC === 'function') {
      const onVideoFrame = (
        now: number,
        meta: { mediaTime: number; presentedFrames: number }
      ) => {
        if (statusRef.current === 'RECORDING') {
          totalMeasuredFrames++;
          windowFrames++;
          if (lastFrameMediaTime > 0) {
            const deltaSec = meta.mediaTime - lastFrameMediaTime;
            if (deltaSec > expectedFramePeriodSec * 1.75) {
              const missed = Math.max(1, Math.round(deltaSec / expectedFramePeriodSec) - 1);
              droppedEstimated += missed;
            }
          }
          lastFrameMediaTime = meta.mediaTime;

          const elapsedWindowMs = now - windowStartPerf;
          if (elapsedWindowMs >= 1000) {
            const measuredFps = Math.round((windowFrames * 1000) / elapsedWindowMs);
            const dropRatio =
              totalMeasuredFrames > 20
                ? Number(((droppedEstimated / (totalMeasuredFrames + droppedEstimated)) * 100).toFixed(1))
                : 0;

            const shouldWarnThermal =
              configRef.current.thermalWarningEnabled &&
              !thermalDismissedRef.current &&
              totalMeasuredFrames > 120 &&
              dropRatio >= 12;

            setPerformance({
              targetFps: configRef.current.fps,
              actualFps: measuredFps,
              droppedFrames: droppedEstimated,
              totalFrames: totalMeasuredFrames,
              droppedRatioPercent: dropRatio,
              encodingStatus: 'Hardware / Surface Active',
              thermalAlertActive: shouldWarnThermal,
              thermalMessage: shouldWarnThermal
                ? `Terdeteksi ${dropRatio}% frame drop (${measuredFps}/${configRef.current.fps} FPS). Pertimbangkan menurunkan FPS atau resolusi.`
                : null,
            });

            windowFrames = 0;
            windowStartPerf = now;
          }
        }
        if (frameProbeVideoRef.current) {
          rVFC.call(frameProbeVideoRef.current, onVideoFrame);
        }
      };
      void probeVideo.play().catch(() => {});
      rVFC.call(probeVideo, onVideoFrame);
    }

    // Start recording with 1500ms chunk cadence for resilient recovery
    recordStartPerfRef.current = window.performance.now();
    pauseStartedPerfRef.current = null;
    accumulatedPausedMsRef.current = 0;

    recorder.start(1500);
    setStatus('RECORDING');
    setPerformance({
      targetFps: configRef.current.fps,
      actualFps: 0,
      droppedFrames: 0,
      totalFrames: 0,
      droppedRatioPercent: 0,
      encodingStatus: 'Encoding active',
      thermalAlertActive: false,
      thermalMessage: null,
    });

    startMeterLoop();
    timerIntervalRef.current = window.setInterval(() => {
      setElapsedMs(computeCurrentElapsedMs());
    }, 200);
  }, [
    capabilities,
    cleanupActiveCaptureResources,
    computeCurrentElapsedMs,
    finalizeRecording,
    startMeterLoop,
    stopMicTest,
    stopRecording,
    triggerHaptic,
  ]);

  const applyThermalStepDown = useCallback(() => {
    triggerHaptic();
    thermalDismissedRef.current = true;
    const nextFps = configRef.current.fps > 60 ? 60 : 30;
    const nextRes = configRef.current.resolution === 'native' ? '1080p' : configRef.current.resolution === '1080p' && nextFps === 30 ? '720p' : configRef.current.resolution;
    const nextBitrate = computeRecommendedBitrateMbps(
      nextRes,
      nextFps,
      configRef.current.codecPreference
    );
    updateConfig({
      fps: nextFps,
      resolution: nextRes,
      bitrateMbps: nextBitrate,
    });
    setPerformance((p) => ({
      ...p,
      thermalAlertActive: false,
      thermalMessage: null,
    }));
    setNoticeMessage(
      `Konfigurasi berikutnya disesuaikan ke ${nextRes} · ${nextFps} FPS · ${nextBitrate} Mbps.`
    );
  }, [triggerHaptic, updateConfig]);

  const dismissThermalAlert = useCallback(() => {
    thermalDismissedRef.current = true;
    setPerformance((p) => ({ ...p, thermalAlertActive: false, thermalMessage: null }));
  }, []);

  const handleRecoverSession = useCallback(
    async (session: PendingRecoverySession) => {
      triggerHaptic();
      const recovered = await recoverSessionToRecording(session);
      await refreshRecordings();
      if (recovered) {
        setNoticeMessage(`Sesi terputus berhasil dipulihkan menjadi ${recovered.filename}.`);
      }
    },
    [refreshRecordings, triggerHaptic]
  );

  const handleDiscardRecovery = useCallback(
    async (sessionId: string) => {
      triggerHaptic();
      await clearRecoverySession(sessionId);
      await refreshRecordings();
      setNoticeMessage('Sesi pemulihan yang belum lengkap telah dibersihkan.');
    },
    [refreshRecordings, triggerHaptic]
  );

  const handleDeleteRecording = useCallback(
    async (id: string) => {
      triggerHaptic();
      await deleteRecording(id);
      await refreshRecordings();
    },
    [refreshRecordings, triggerHaptic]
  );

  const handleSaveRecordingEntry = useCallback(
    async (entry: RecordingEntry) => {
      await saveRecording(entry);
      await refreshRecordings();
    },
    [refreshRecordings]
  );

  const handleUpdateRecordingBookmarks = useCallback(
    async (id: string, updated: BookmarkEntry[]) => {
      await updateRecordingBookmarks(id, updated);
      await refreshRecordings();
    },
    [refreshRecordings]
  );

  const clearError = useCallback(() => setActiveError(null), []);
  const clearNotice = useCallback(() => setNoticeMessage(null), []);

  return {
    config,
    updateConfig,
    applySmartPreset,
    status,
    capabilities,
    refreshCapabilities,
    recordings,
    recoverySessions,
    elapsedMs,
    bookmarks,
    audioMeter,
    isMicTesting,
    toggleMicTest,
    previewStream,
    performance,
    activeError,
    clearError,
    noticeMessage,
    clearNotice,
    startRecording,
    stopRecording,
    pauseRecording,
    resumeRecording,
    addBookmark,
    applyThermalStepDown,
    dismissThermalAlert,
    handleRecoverSession,
    handleDiscardRecovery,
    handleDeleteRecording,
    handleSaveRecordingEntry,
    handleUpdateRecordingBookmarks,
    refreshRecordings,
  };
}
