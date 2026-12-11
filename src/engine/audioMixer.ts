import { AudioMeterState, SampleRateOption } from '../types/recorder';

/**
 * Real-time Dual-Source Audio DSP Mixer with Soft-Clipping Limiter.
 * Mirrors native C++ soft-clipping mixer architecture using Web Audio API nodes:
 * [Display Audio] -> GainNode -\
 *                               +-> WaveShaper (tanh soft-clip) -> DynamicsCompressor (safety ceiling) -> Destination & Analyser
 * [Microphone]    -> GainNode -/
 */
export class AudioMixerEngine {
  private ctx: AudioContext | null = null;
  private internalSource: MediaStreamAudioSourceNode | null = null;
  private micSource: MediaStreamAudioSourceNode | null = null;
  private internalGain: GainNode | null = null;
  private micGain: GainNode | null = null;
  private internalAnalyser: AnalyserNode | null = null;
  private micAnalyser: AnalyserNode | null = null;
  private masterAnalyser: AnalyserNode | null = null;
  private softClipper: WaveShaperNode | null = null;
  private safetyLimiter: DynamicsCompressorNode | null = null;
  private destination: MediaStreamAudioDestinationNode | null = null;
  private keepAliveGain: GainNode | null = null;

  // Pre-allocated Float32 buffers to eliminate GC pressure on meter ticks
  private internalBuf = new Float32Array(512);
  private micBuf = new Float32Array(512);
  private masterBuf = new Float32Array(512);

  private softClipEnabled = true;
  private micMuted = false;
  private currentMicGainValue = 0.9;
  private currentInternalGainValue = 1.0;

  private buildSoftClipCurve(drive = 1.35): Float32Array<ArrayBuffer> {
    const samples = 4096;
    const buffer = new ArrayBuffer(samples * 4);
    const curve = new Float32Array(buffer);
    const norm = Math.tanh(drive);
    for (let i = 0; i < samples; i++) {
      const x = (i * 2) / samples - 1;
      // Linear below ~-6dBFS, smooth hyperbolic tangent saturation near 0dBFS
      if (Math.abs(x) < 0.5) {
        curve[i] = x;
      } else {
        curve[i] = Math.tanh(x * drive) / norm;
      }
    }
    return curve;
  }

  private buildLinearCurve(): Float32Array<ArrayBuffer> {
    const samples = 256;
    const buffer = new ArrayBuffer(samples * 4);
    const curve = new Float32Array(buffer);
    for (let i = 0; i < samples; i++) {
      curve[i] = (i * 2) / samples - 1;
    }
    return curve;
  }

  public async initialize(options: {
    sampleRate: SampleRateOption;
    displayStream: MediaStream | null;
    micStream: MediaStream | null;
    internalGain: number;
    micGain: number;
    micMuted: boolean;
    softClipEnabled: boolean;
  }): Promise<MediaStream | null> {
    this.dispose();

    const hasInternalAudio = Boolean(
      options.displayStream && options.displayStream.getAudioTracks().length > 0
    );
    const hasMicAudio = Boolean(
      options.micStream && options.micStream.getAudioTracks().length > 0
    );

    if (!hasInternalAudio && !hasMicAudio) {
      return null;
    }

    const AudioCtx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;

    this.ctx = new AudioCtx({
      sampleRate: options.sampleRate,
      latencyHint: 'interactive',
    });

    if (this.ctx.state === 'suspended') {
      await this.ctx.resume();
    }

    this.softClipEnabled = options.softClipEnabled;
    this.currentInternalGainValue = options.internalGain;
    this.currentMicGainValue = options.micGain;
    this.micMuted = options.micMuted;

    // Master Soft-Clipping WaveShaper + Safety Limiter
    this.softClipper = this.ctx.createWaveShaper();
    this.softClipper.oversample = '2x';
    this.softClipper.curve = options.softClipEnabled
      ? this.buildSoftClipCurve(1.45)
      : this.buildLinearCurve();

    this.safetyLimiter = this.ctx.createDynamicsCompressor();
    this.safetyLimiter.threshold.value = -1.5;
    this.safetyLimiter.knee.value = 3;
    this.safetyLimiter.ratio.value = 16;
    this.safetyLimiter.attack.value = 0.002;
    this.safetyLimiter.release.value = 0.08;

    this.masterAnalyser = this.ctx.createAnalyser();
    this.masterAnalyser.fftSize = 512;

    this.destination = this.ctx.createMediaStreamDestination();

    // Silent keepalive oscillator keeps AudioContext clock progressing even during silence
    this.keepAliveGain = this.ctx.createGain();
    this.keepAliveGain.gain.value = 0;
    const osc = this.ctx.createOscillator();
    osc.connect(this.keepAliveGain);
    this.keepAliveGain.connect(this.destination);
    osc.start();

    this.softClipper.connect(this.safetyLimiter);
    this.safetyLimiter.connect(this.masterAnalyser);
    this.masterAnalyser.connect(this.destination);

    if (hasInternalAudio && options.displayStream) {
      const audioOnlyStream = new MediaStream(options.displayStream.getAudioTracks());
      this.internalSource = this.ctx.createMediaStreamSource(audioOnlyStream);
      this.internalGain = this.ctx.createGain();
      this.internalGain.gain.value = options.internalGain;
      this.internalAnalyser = this.ctx.createAnalyser();
      this.internalAnalyser.fftSize = 512;

      this.internalSource.connect(this.internalGain);
      this.internalGain.connect(this.internalAnalyser);
      this.internalAnalyser.connect(this.softClipper);
    }

    if (hasMicAudio && options.micStream) {
      const micOnlyStream = new MediaStream(options.micStream.getAudioTracks());
      this.micSource = this.ctx.createMediaStreamSource(micOnlyStream);
      this.micGain = this.ctx.createGain();
      this.micGain.gain.value = options.micMuted ? 0 : options.micGain;
      this.micAnalyser = this.ctx.createAnalyser();
      this.micAnalyser.fftSize = 512;

      this.micSource.connect(this.micGain);
      this.micGain.connect(this.micAnalyser);
      this.micAnalyser.connect(this.softClipper);
    }

    return this.destination.stream;
  }

  public setInternalGain(gain: number): void {
    this.currentInternalGainValue = gain;
    if (this.internalGain && this.ctx) {
      this.internalGain.gain.setTargetAtTime(gain, this.ctx.currentTime, 0.015);
    }
  }

  public setMicGain(gain: number): void {
    this.currentMicGainValue = gain;
    if (this.micGain && this.ctx && !this.micMuted) {
      this.micGain.gain.setTargetAtTime(gain, this.ctx.currentTime, 0.015);
    }
  }

  public setMicMuted(muted: boolean): void {
    this.micMuted = muted;
    if (this.micGain && this.ctx) {
      const target = muted ? 0 : this.currentMicGainValue;
      this.micGain.gain.setTargetAtTime(target, this.ctx.currentTime, 0.01);
    }
  }

  public setSoftClipEnabled(enabled: boolean): void {
    this.softClipEnabled = enabled;
    if (this.softClipper) {
      this.softClipper.curve = enabled
        ? this.buildSoftClipCurve(1.45)
        : this.buildLinearCurve();
    }
  }

  private computeRmsAndPeakDb(
    analyser: AnalyserNode | null,
    buf: Float32Array<ArrayBuffer>
  ): { rmsDb: number; peakDb: number } {
    if (!analyser) return { rmsDb: -60, peakDb: -60 };
    analyser.getFloatTimeDomainData(buf);
    let sumSq = 0;
    let peak = 0;
    for (let i = 0; i < buf.length; i++) {
      const s = Math.abs(buf[i]);
      sumSq += s * s;
      if (s > peak) peak = s;
    }
    const rms = Math.sqrt(sumSq / buf.length);
    const rmsDb = rms > 0.0001 ? Math.max(-60, Math.min(0, 20 * Math.log10(rms))) : -60;
    const peakDb = peak > 0.0001 ? Math.max(-60, Math.min(0, 20 * Math.log10(peak))) : -60;
    return { rmsDb, peakDb };
  }

  public sampleMeters(): AudioMeterState {
    const internal = this.computeRmsAndPeakDb(this.internalAnalyser, this.internalBuf);
    const mic = this.computeRmsAndPeakDb(this.micAnalyser, this.micBuf);
    const master = this.computeRmsAndPeakDb(this.masterAnalyser, this.masterBuf);
    const reduction = this.safetyLimiter ? this.safetyLimiter.reduction : 0;

    return {
      internalRmsDb: internal.rmsDb,
      micRmsDb: mic.rmsDb,
      masterPeakDb: master.peakDb,
      limiterEngaged: this.softClipEnabled && (master.peakDb > -3.5 || reduction < -0.5),
      internalTrackActive: this.internalSource !== null && this.currentInternalGainValue > 0,
      micTrackActive: this.micSource !== null && !this.micMuted,
    };
  }

  public dispose(): void {
    try {
      this.internalSource?.disconnect();
      this.micSource?.disconnect();
      this.internalGain?.disconnect();
      this.micGain?.disconnect();
      this.internalAnalyser?.disconnect();
      this.micAnalyser?.disconnect();
      this.softClipper?.disconnect();
      this.safetyLimiter?.disconnect();
      this.masterAnalyser?.disconnect();
      this.keepAliveGain?.disconnect();
      if (this.ctx && this.ctx.state !== 'closed') {
        void this.ctx.close();
      }
    } catch {
      // Safe cleanup
    } finally {
      this.ctx = null;
      this.internalSource = null;
      this.micSource = null;
      this.internalGain = null;
      this.micGain = null;
      this.internalAnalyser = null;
      this.micAnalyser = null;
      this.softClipper = null;
      this.safetyLimiter = null;
      this.masterAnalyser = null;
      this.destination = null;
      this.keepAliveGain = null;
    }
  }
}
