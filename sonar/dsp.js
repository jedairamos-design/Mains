// Sonar signal processing. No DOM or audio APIs, so it runs in Node for tests.
(function (root) {
  const SPEED = 343; // m/s in air at about 20 °C
  const SWEEP = 4000; // Hz covered by each chirp; about 4 cm resolution
  const CHIRP_S = 0.005;
  const PERIOD_S = 0.12; // gap between pings, so that a room's echoes die away
  const BLIND_M = 0.3; // nearer than this, the direct sound hides the echo

  function fft(re, im, inverse) {
    const n = re.length;
    for (let i = 1, j = 0; i < n; i++) {
      let bit = n >> 1;
      for (; j & bit; bit >>= 1) j ^= bit;
      j ^= bit;
      if (i < j) {
        [re[i], re[j]] = [re[j], re[i]];
        [im[i], im[j]] = [im[j], im[i]];
      }
    }
    for (let len = 2; len <= n; len <<= 1) {
      const half = len >> 1;
      const step = ((inverse ? 2 : -2) * Math.PI) / len;
      for (let k = 0; k < half; k++) {
        const c = Math.cos(step * k), s = Math.sin(step * k);
        for (let i = k; i < n; i += len) {
          const j = i + half;
          const r = re[j] * c - im[j] * s, m = re[j] * s + im[j] * c;
          re[j] = re[i] - r; im[j] = im[i] - m;
          re[i] += r; im[i] += m;
        }
      }
    }
    if (inverse) for (let i = 0; i < n; i++) { re[i] /= n; im[i] /= n; }
  }

  // Hann-windowed linear sweep, as a function of time so echoes can land between samples.
  function chirpAt(t, centre) {
    if (t < 0 || t > CHIRP_S) return 0;
    const f0 = centre - SWEEP / 2;
    const w = 0.5 - 0.5 * Math.cos((2 * Math.PI * t) / CHIRP_S);
    return w * Math.sin(2 * Math.PI * (f0 * t + (SWEEP / (2 * CHIRP_S)) * t * t));
  }

  function median(values) {
    const a = Array.from(values).sort((x, y) => x - y);
    return a.length ? a[a.length >> 1] : 0;
  }

  class Sonar {
    constructor(sampleRate, centre) {
      this.sr = sampleRate;
      this.centre = Math.min(centre, sampleRate / 2 - SWEEP / 2 - 200);
      this.period = Math.round(PERIOD_S * sampleRate);
      this.n = 1;
      while (this.n < 2 * this.period + CHIRP_S * sampleRate) this.n <<= 1;
      this.binM = SPEED / (2 * sampleRate); // metres per sample of delay
      this.bins = Math.ceil(5.6 / this.binM);
      this.refRe = new Float64Array(this.n);
      this.refIm = new Float64Array(this.n);
      for (let i = 0; i <= CHIRP_S * sampleRate; i++) this.refRe[i] = chirpAt(i / sampleRate, this.centre);
      fft(this.refRe, this.refIm);
      this.power = null;
      this.background = null;
      this.learning = null;
      this.recent = [];
    }

    // One full period: play it on a loop.
    pingBuffer() {
      const out = new Float32Array(this.period);
      for (let i = 0; i <= CHIRP_S * this.sr; i++) out[i] = chirpAt(i / this.sr, this.centre);
      return out;
    }

    // Average the next few pings and subtract them from every later one.
    learnBackground(pings = 10) {
      this.background = null;
      this.power = null;
      this.recent = [];
      this.learning = { left: pings, total: pings, re: new Float64Array(this.bins), im: new Float64Array(this.bins) };
    }
    clearBackground() { this.background = this.learning = this.power = null; this.recent = []; }

    // samples: this.n recorded samples. Call again after moving on by this.period.
    process(samples) {
      const { n, period, bins, refRe, refIm } = this;
      const re = Float64Array.from(samples), im = new Float64Array(n);
      fft(re, im);
      // Matched filter. Keeping positive frequencies only gives an analytic
      // signal, whose magnitude is a smooth echo envelope.
      for (let i = 0; i < n; i++) {
        if (i === 0 || i >= n / 2) { re[i] = im[i] = 0; continue; }
        const r = re[i] * refRe[i] + im[i] * refIm[i];
        im[i] = im[i] * refRe[i] - re[i] * refIm[i];
        re[i] = r;
      }
      const specRe = re.slice(), specIm = im.slice();
      fft(re, im, true);
      const mag = (i) => Math.hypot(re[i], im[i]);

      // Time zero is the chirp heard straight from the speaker: the loudest
      // peak, or an earlier one nearly as loud if a wall happened to beat it.
      let peak = 1, top = 0;
      for (let i = 1; i < period; i++) { const m = mag(i); if (m > top) { top = m; peak = i; } }
      let zero = peak;
      for (let i = Math.max(1, peak - Math.round(0.02 * this.sr)); i < peak; i++) {
        const m = mag(i);
        if (m > 0.5 * top && m >= mag(i - 1) && m > mag(i + 1)) { zero = i; break; }
      }
      const quiet = [];
      for (let i = zero + Math.round(0.75 * period); i < zero + 0.95 * period; i += 3) quiet.push(mag(i));
      // The true peak falls between samples. Shift the whole signal so that it
      // lands on one, or background subtraction would leave a residue.
      const pa = mag(zero - 1), pb = mag(zero), pc = mag(zero + 1), q = pa - 2 * pb + pc;
      const shift = q ? (0.5 * (pa - pc)) / q : 0;
      for (let i = 1; i < n / 2; i++) {
        const w = (2 * Math.PI * i * shift) / n, c = Math.cos(w), s = Math.sin(w);
        re[i] = specRe[i] * c - specIm[i] * s;
        im[i] = specRe[i] * s + specIm[i] * c;
      }
      re.fill(0, n / 2); im.fill(0, n / 2); re[0] = im[0] = 0;
      fft(re, im, true);
      const direct = mag(zero);
      const noise = median(quiet) / (direct || 1);
      const signalDb = direct ? -20 * Math.log10(noise + 1e-6) : 0;
      if (signalDb < 20) { this.recent = []; return { heard: false, signalDb, distance: null, profile: null }; }

      // Dividing by the direct peak removes its level and phase, so every
      // ping is on the same scale and can be compared with the others.
      const d2 = direct * direct, zr = re[zero] / d2, zi = -im[zero] / d2;
      const L = this.learning, B = this.background;
      const first = !this.power;
      if (first) this.power = new Float64Array(bins);
      const profile = new Float32Array(bins);
      for (let i = 0; i < bins; i++) {
        const a = re[zero + i], b = im[zero + i];
        let r = a * zr - b * zi, m = a * zi + b * zr;
        if (L) { L.re[i] += r / L.total; L.im[i] += m / L.total; }
        if (B) { r -= B.re[i]; m -= B.im[i]; }
        const p = r * r + m * m;
        this.power[i] = first ? p : 0.65 * this.power[i] + 0.35 * p;
        profile[i] = Math.sqrt(this.power[i]);
      }
      if (L && --L.left === 0) { this.background = L; this.learning = null; this.power = null; }

      const echoes = L ? [] : this.findEchoes(profile, noise);
      this.recent.push(echoes.length ? echoes[0].distance : null);
      if (this.recent.length > 5) this.recent.shift();
      const seen = this.recent.filter((d) => d !== null);
      return {
        heard: true, signalDb, profile, echoes, learning: !!L,
        distance: seen.length >= 3 ? median(seen) : null,
      };
    }

    // Peaks that stand clear of both the noise and their own surroundings,
    // strongest first once the loss with distance is allowed for.
    findEchoes(profile, noise) {
      const at = (m) => Math.round(m / this.binM);
      const near = at(0.12), far = at(0.6), end = Math.min(at(5), profile.length - 2);
      const found = [];
      for (let i = at(BLIND_M); i <= end; i++) {
        const v = profile[i];
        if (v < 5 * noise || v < profile[i - 1] || v <= profile[i + 1]) continue;
        const around = [];
        for (let k = Math.max(at(BLIND_M), i - far); k <= Math.min(end, i + far); k += 2) {
          if (Math.abs(k - i) > near) around.push(profile[k]);
        }
        if (v < 3 * median(around)) continue;
        // Parabola through three points gives a position finer than one sample.
        const a = profile[i - 1], c = profile[i + 1], q = a - 2 * v + c;
        const distance = (i + (q ? (0.5 * (a - c)) / q : 0)) * this.binM;
        found.push({ distance, level: v, score: v * distance });
      }
      return found.sort((x, y) => y.score - x.score).slice(0, 4);
    }
  }

  // Fake microphone signal: direct chirp plus echoes [{distance, level}].
  function simulate({ sampleRate, centre, count, start = 0, echoes = [], noise = 0.002, offset = 0.0317, random = Math.random }) {
    const out = new Float32Array(count);
    const paths = [{ distance: 0, level: 1 }, ...echoes];
    const period = Math.round(PERIOD_S * sampleRate) / sampleRate;
    for (let i = 0; i < count; i++) {
      const t = (start + i) / sampleRate - offset;
      let v = noise * (random() * 2 - 1);
      for (const p of paths) {
        const u = t - (2 * p.distance) / SPEED;
        v += 0.3 * p.level * chirpAt(((u % period) + period) % period, centre);
      }
      out[i] = v;
    }
    return out;
  }

  const api = { Sonar, simulate, SWEEP, BLIND_M };
  if (typeof module !== 'undefined') module.exports = api; else root.SonarDSP = api;
})(globalThis);
