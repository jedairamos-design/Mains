import test from 'node:test';
import assert from 'node:assert/strict';
import { step, summarise, metres, gpx } from './core.js';

const T0 = new Date(2026, 5, 1, 9).getTime();
const LAT = 1 / 111195; // one metre north, in degrees
function run(fixes, session = 1, pts = []) {
  for (const f of fixes) {
    const p = step(pts.at(-1), { lon: 0, acc: 8, ...f, lat: f.m * LAT }, f.s ?? session);
    if (p) pts.push(p);
  }
  return pts;
}
const move = (t, m, secs, v, known = true) =>
  Array.from({ length: secs }, (_, i) => ({ t: t + (i + 1) * 1000, m: m + (i + 1) * v, v: known ? v : null }));
// Edge loss is bounded: the first fix plus under one threshold at the end of each run.
const near = (a, b, tol) => assert.ok(Math.abs(a - b) <= tol, `${a} is not within ${tol} of ${b}`);

test('a steady drive measures its real length', () => {
  const s = summarise(run(move(T0, 0, 600, 20)));
  near(s.total, 12000, 80);
  assert.equal(s.items[0].mode, 'drive');
});
test('walking is walking, even when the phone reports no speed', () => {
  const s = summarise(run(move(T0, 0, 900, 1.4, false)));
  near(s.total, 1260, 25);
  assert.equal(s.drive, 0);
});
test('drift while parked adds nothing', () => {
  const fixes = Array.from({ length: 3600 }, (_, i) => ({ t: T0 + i * 1000, m: 12 * Math.sin(i * 1.7), v: 0, acc: 15 }));
  assert.equal(summarise(run(fixes)).total, 0);
});
test('drive, park, walk becomes three items', () => {
  const a = move(T0, 0, 300, 15), t1 = T0 + 300e3;
  const b = move(t1, 4500, 600, 0), t2 = t1 + 600e3;
  const s = summarise(run([...a, ...b, ...move(t2, 4500, 300, 1.4)]));
  assert.deepEqual(s.items.map((i) => i.mode ?? i.type), ['drive', 'stop', 'walk']);
  near(s.walk, 420, 40);
});
test('glitches and poor fixes are ignored', () => {
  const f = move(T0, 0, 60, 10);
  f.splice(30, 0, { t: T0 + 30500, m: 50000, v: 10 }, { t: T0 + 30600, m: 900, v: 10, acc: 500 });
  near(summarise(run(f)).total, 600, 40);
});
test('lost contact is a flagged straight-line estimate', () => {
  const s = summarise(run([...move(T0, 0, 60, 15), ...move(T0 + 660e3, 9900, 60, 15)]));
  near(s.total, 10800, 60);
  near(s.estimated, 9015, 60);
});
test('no fixes while parked counts as a stop', () => {
  const s = summarise(run([...move(T0, 0, 60, 15), ...move(T0 + 660e3, 900, 60, 15)]));
  assert.deepEqual(s.items.map((i) => i.type), ['leg', 'stop', 'leg']);
  assert.equal(s.estimated, 0);
});
test('distance between recordings is not counted', () => {
  const s = summarise(run(move(T0 + 3600e3, 50000, 60, 15), 2, run(move(T0, 0, 60, 15))));
  near(s.total, 1800, 120);
  assert.equal(s.items[1].type, 'off');
});
test('midnight starts a new day without losing distance', () => {
  const p = run(move(new Date(2026, 5, 1, 23, 59).getTime(), 0, 120, 15));
  assert.equal(new Set(p.map((x) => x.day)).size, 2);
  near(p.reduce((n, x) => n + x.d, 0), 1800, 60);
});
test('mode can be overridden and GPX has every point', () => {
  const p = run(move(T0, 0, 60, 15));
  assert.equal(summarise(p, { [p[0].t]: 'walk' }).drive, 0);
  assert.equal(gpx('x', p).match(/<trkpt/g).length, p.length);
  near(metres({ lat: 0, lon: 0 }, { lat: 0, lon: 1 }), 111195, 1);
});
