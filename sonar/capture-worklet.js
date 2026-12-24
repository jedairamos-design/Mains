// Hands microphone samples to the page in blocks of 1024.
registerProcessor('capture', class extends AudioWorkletProcessor {
  constructor() { super(); this.block = new Float32Array(1024); this.used = 0; }
  process(inputs) {
    const x = inputs[0][0];
    if (x) for (let i = 0; i < x.length; i++) {
      this.block[this.used++] = x[i];
      if (this.used === 1024) { this.port.postMessage(this.block.slice()); this.used = 0; }
    }
    return true;
  }
});
