// Run with: node --test sonar/
const test = require('node:test');
const assert = require('node:assert');
const { Sonar, simulate } = require('./dsp.js');

function seeded() { let s = 7; return () => (s = (s * 16807) % 2147483647) / 2147483647; }
function run(sampleRate, centre, echoes, { noise = 0.002, pings = 8, sonar = new Sonar(sampleRate, centre), offset } = {}) {
  const x = simulate({ sampleRate, centre: sonar.centre, count: sonar.n + pings * sonar.period, echoes, noise, offset, random: seeded() });
  let r;
  for (let k = 0; k < pings; k++) r = sonar.process(x.subarray(k * sonar.period, k * sonar.period + sonar.n));
  return r;
}

for (const sr of [44100, 48000]) for (const centre of [4000, 7000, 19000]) for (const d of [0.4, 1, 2.37, 4]) {
  test(`${sr} Hz, ${centre / 1000} kHz: wall at ${d} m`, () => {
    const r = run(sr, centre, [{ distance: d, level: 0.1 / d }]);
    assert.ok(Math.abs(r.distance - d) < 0.01, `got ${r.distance}`);
  });
}
test('works wherever the ping falls in the recording', () => {
  for (const offset of [0, 0.0001, 0.06, 0.1, 0.1199]) {
    const r = run(48000, 7000, [{ distance: 1.5, level: 0.08 }], { offset });
    assert.ok(Math.abs(r.distance - 1.5) < 0.01, `offset ${offset}: ${r.distance}`);
  }
});
test('separates two objects 12 cm apart', () => {
  const r = run(48000, 7000, [{ distance: 1, level: 0.1 }, { distance: 1.12, level: 0.1 }]);
  const near = (d) => r.echoes.some((e) => Math.abs(e.distance - d) < 0.02);
  assert.ok(near(1) && near(1.12), JSON.stringify(r.echoes));
});
test('open space gives no distance', () => {
  const r = run(48000, 7000, []);
  assert.equal(r.heard, true);
  assert.equal(r.distance, null);
});
test('noise without a chirp is reported as not heard', () => {
  const s = new Sonar(48000, 7000), rnd = seeded();
  assert.equal(s.process(Float32Array.from({ length: s.n }, () => rnd() - 0.5)).heard, false);
  assert.equal(s.process(new Float32Array(s.n)).heard, false);
});
test('learned background is ignored, a new object is not', () => {
  const sonar = new Sonar(48000, 7000), fixed = { distance: 0.6, level: 0.2 };
  sonar.learnBackground(10);
  run(48000, 7000, [fixed], { sonar, pings: 10 });
  assert.equal(run(48000, 7000, [fixed], { sonar, offset: 0.05003 }).distance, null);
  const r = run(48000, 7000, [fixed, { distance: 1.4, level: 0.05 }], { sonar, offset: 0.0712 });
  assert.ok(Math.abs(r.distance - 1.4) < 0.01, `got ${r.distance}`);
});
