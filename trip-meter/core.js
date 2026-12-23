// Pure distance and timeline logic. No browser APIs, so it can be tested in Node.
export const MAX_ACCURACY = 60;      // metres; worse fixes are thrown away
const MAX_SPEED = 70;                // m/s (250 km/h); faster jumps are GPS glitches
const LOST_AFTER = 90_000;           // no fixes for this long counts as lost contact
export const STOP_AFTER = 180_000;   // staying put this long is a stop
const DRIVE_SPEED = 5;               // m/s (18 km/h)

const rad = (d) => (d * Math.PI) / 180;
export function metres(a, b) {
  const h = Math.sin(rad(b.lat - a.lat) / 2) ** 2 +
    Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(rad(b.lon - a.lon) / 2) ** 2;
  return 12742000 * Math.asin(Math.min(1, Math.sqrt(h)));
}

export function dayKey(t) {
  const d = new Date(t);
  return [d.getFullYear(), d.getMonth() + 1, d.getDate()].map((n) => String(n).padStart(2, '0')).join('-');
}

/* Compare a GPS fix with the last saved point.
   Returns a new point if you really moved, or null. While you stay put it
   extends anchor.last, which is how stops are found later.
   Point: t arrival, last still here at, d metres from previous, v m/s, s session,
   gap true when d is a straight-line estimate across lost contact. */
export function step(anchor, fix, session) {
  if (!(fix.acc <= MAX_ACCURACY)) return null;
  const point = { t: fix.t, last: fix.t, lat: fix.lat, lon: fix.lon, d: 0, v: fix.v ?? 0, s: session, day: dayKey(fix.t) };
  if (!anchor || anchor.s !== session) return point;
  const since = fix.t - anchor.last;
  if (since <= 0) return null;

  const dist = metres(anchor, fix);
  let need = Math.max(10, fix.acc, (fix.v ?? 0) * 2);
  if (fix.v != null && fix.v < 0.5) need = Math.max(30, need * 2); // standing still: ignore drift
  if (Math.max(0, dist - need) / Math.max(1, since / 1000) > MAX_SPEED) return null;

  const gap = since > LOST_AFTER && dist > 200;
  if (dist < need) {
    if (point.day !== anchor.day) return { ...point, lat: anchor.lat, lon: anchor.lon, v: 0 };
    anchor.last = fix.t;
    return null;
  }
  if (!gap && since > LOST_AFTER && point.day === anchor.day) anchor.last = fix.t;
  point.d = dist;
  if (gap) { point.gap = true; point.v = dist / (since / 1000); }
  else point.v = fix.v ?? dist / ((fix.t - anchor.t) / 1000);
  return point;
}

/* Turn one day's points into legs, stops and untracked periods. */
export function summarise(points, modes = {}) {
  const items = [];
  let leg = null, total = 0;
  const close = () => {
    if (leg && leg.d >= 80) {
      const fast = leg.points.reduce((n, p, i) => n + (i && p.v > DRIVE_SPEED ? p.d : 0), 0);
      leg.mode = modes[leg.id] ?? (fast > leg.d / 2 ? 'drive' : 'walk');
      items.push(leg);
    }
    leg = null;
  };
  const open = (p) => { leg = { type: 'leg', id: p.t, from: p.last, to: p.last, d: 0, estimated: 0, points: [p] }; };

  points.forEach((p, i) => {
    const prev = points[i - 1];
    total += p.d;
    if (!prev || prev.s !== p.s) {
      close();
      if (prev && p.t - prev.last > STOP_AFTER) items.push({ type: 'off', from: prev.last, to: p.t });
      open(p);
    } else {
      leg.points.push(p);
      leg.d += p.d;
      leg.to = p.t;
      if (p.gap) leg.estimated += p.d;
    }
    if (p.last - p.t >= STOP_AFTER) {
      close();
      const before = items.at(-1);
      if (before?.type === 'stop' && metres(before, p) < 100) before.to = p.last;
      else items.push({ type: 'stop', from: p.t, to: p.last, lat: p.lat, lon: p.lon });
      open(p);
    }
  });
  close();
  const legs = items.filter((i) => i.type === 'leg');
  const drive = legs.reduce((n, l) => n + (l.mode === 'drive' ? l.d : 0), 0);
  return {
    items, total, drive, walk: Math.max(0, total - drive),
    estimated: legs.reduce((n, l) => n + l.estimated, 0),
    driveTime: legs.reduce((n, l) => n + (l.mode === 'drive' ? l.to - l.from : 0), 0),
  };
}

export function gpx(day, points) {
  const segs = [];
  points.forEach((p, i) => {
    if (!i || points[i - 1].s !== p.s) segs.push([]);
    segs.at(-1).push(`<trkpt lat="${p.lat}" lon="${p.lon}"><time>${new Date(p.t).toISOString()}</time></trkpt>`);
  });
  return `<?xml version="1.0" encoding="UTF-8"?>\n<gpx version="1.1" creator="Trip meter" xmlns="http://www.topografix.com/GPX/1/1"><trk><name>${day}</name>${segs.map((s) => `<trkseg>${s.join('')}</trkseg>`).join('')}</trk></gpx>`;
}
