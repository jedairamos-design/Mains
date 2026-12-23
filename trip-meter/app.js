import { step, summarise, metres, dayKey, gpx } from './core.js';

const $ = (id) => document.getElementById(id);
const L = window.L;

/* ---------- storage: IndexedDB on this phone ---------- */
const wait = (r) => new Promise((ok, no) => { r.onsuccess = () => ok(r.result); r.onerror = () => no(r.error); });
const opening = indexedDB.open('trip-meter', 1);
opening.onupgradeneeded = () => {
  opening.result.createObjectStore('points', { keyPath: 't' }).createIndex('day', 'day');
  opening.result.createObjectStore('days', { keyPath: 'day' });
  opening.result.createObjectStore('meta');
};
const db = await wait(opening);
const store = (name, mode = 'readonly') => db.transaction(name, mode).objectStore(name);
const saved = (r) => wait(r).catch((e) => toast(`Could not save: ${e?.message ?? 'storage problem'}`));
const pointsOf = (day) => wait(store('points').index('day').getAll(day));

const state = {
  recording: false, session: 0, trip: 0, places: [], modes: {},
  unit: /^en-(US|GB|LR)|^my/i.test(navigator.language) ? 'mi' : 'km',
  ...(await wait(store('meta').get('state'))),
};
const saveState = () => saved(store('meta', 'readwrite').put(state, 'state'));

/* ---------- formatting ---------- */
const per = () => (state.unit === 'mi' ? 1609.344 : 1000);
const dist = (m) => `${(m / per()).toFixed(m / per() >= 100 ? 0 : 1)} ${state.unit}`;
const speed = (v) => `${Math.round((v * 3600) / per())} ${state.unit === 'mi' ? 'mph' : 'km/h'}`;
const clock = (t) => new Date(t).toLocaleTimeString([], { hour: 'numeric', minute: '2-digit' });
const lasted = (ms) => { const m = Math.round(ms / 60000); return m < 60 ? `${m} min` : `${Math.floor(m / 60)} h ${m % 60} min`; };
const dateOf = (day) => new Date(`${day}T12:00`);
const nice = (day, long) => day === dayKey(Date.now()) ? 'Today'
  : dateOf(day).toLocaleDateString([], long ? { weekday: 'long', day: 'numeric', month: 'short' } : { weekday: 'short', day: 'numeric', month: 'short' });
const el = (tag, text, cls) => { const e = document.createElement(tag); if (text != null) e.textContent = text; if (cls) e.className = cls; return e; };

/* ---------- small UI helpers ---------- */
let toastTimer;
function toast(text, action, run) {
  const [label, button] = $('toast').children;
  label.textContent = text;
  button.hidden = !action;
  button.textContent = action ?? '';
  button.onclick = () => { $('toast').hidden = true; run(); };
  $('toast').hidden = false;
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => { $('toast').hidden = true; }, 7000);
}
function ask(question, value, yes = 'Save') {
  $('question').textContent = question;
  $('answer').hidden = value == null;
  $('answer').value = value ?? '';
  $('yes').textContent = yes;
  $('ask').returnValue = '';
  $('ask').showModal();
  return new Promise((ok) => {
    $('ask').onclose = () => ok($('ask').returnValue === 'yes' ? (value == null ? true : $('answer').value.trim()) : null);
  });
}
// Enter submits with the first button, which is Cancel, so send it to Save instead.
$('answer').onkeydown = (e) => { if (e.key === 'Enter') { e.preventDefault(); $('ask').close('yes'); } };

async function saveFile(name, text, type) {
  const file = new File([text], name, { type });
  if (navigator.canShare?.({ files: [file] })) {
    try { return await navigator.share({ files: [file] }); } catch (e) { if (e.name === 'AbortError') return; }
  }
  const a = el('a');
  a.href = URL.createObjectURL(file);
  a.download = name;
  a.click();
  setTimeout(() => URL.revokeObjectURL(a.href), 60000);
}

/* ---------- recording ---------- */
let viewing = dayKey(Date.now());   // the day on screen
let points = await pointsOf(viewing);
let anchor = (await wait(store('points').openCursor(null, 'prev')))?.value ?? null;
let watch = null, lock = null, lastFix = null, status = 'Not recording', release = null;
let lastSaved = 0, pending = null;
const live = () => viewing === dayKey(Date.now());

function flush() {
  if (anchor && anchor.last > lastSaved) { lastSaved = anchor.last; saved(store('points', 'readwrite').put(anchor)); }
}
async function saveDay(day) {
  const s = summarise(await pointsOf(day), state.modes);
  if (s.total || s.items.length) await saved(store('days', 'readwrite').put({ day, total: s.total, drive: s.drive }));
}

function onFix({ coords: c, timestamp }) {
  // Some phones report odd timestamps; trust the clock if so.
  const t = Math.abs(Date.now() - timestamp) < 60000 ? Math.round(timestamp) : Date.now();
  const v = c.speed != null && c.speed >= 0 ? c.speed : null;
  const p = step(anchor, { t, lat: c.latitude, lon: c.longitude, acc: c.accuracy, v }, state.session);
  lastFix = { at: Date.now(), v: v ?? p?.v ?? lastFix?.v ?? 0, lat: c.latitude, lon: c.longitude };
  status = c.accuracy > 60 ? 'Recording, but GPS is weak here' : 'Recording';
  if (p) {
    flush();
    const wasLive = anchor && viewing === anchor.day;
    if (anchor && p.day !== anchor.day) {
      saveDay(anchor.day);
      if (wasLive) { viewing = p.day; points = []; }
    }
    anchor = p;
    saved(store('points', 'readwrite').put(p));
    state.trip += p.d;
    if (viewing === p.day && points.at(-1) !== p) points.push(p);
    pending ??= setTimeout(() => { pending = null; saveState(); saveDay(anchor.day).then(drawHistory); drawDay(); }, 4000);
    drawMeter();
  } else if (anchor && anchor.last - lastSaved > 10000) flush();
  drawNow();
}
function onGpsError(e) {
  if (e.code === 1) {
    stop();
    status = 'Location is blocked. Allow it for this app in your phone settings, then press Start.';
  } else status = 'Looking for GPS. It works best outdoors or by a window.';
  drawNow();
}
async function keepAwake() {
  try { if (state.recording && document.visibilityState === 'visible') lock = await navigator.wakeLock.request('screen'); }
  catch { lock = null; }
}
// Only one open copy of the app may record, or distance would be counted twice.
const claim = () => new Promise((ok) => {
  if (!navigator.locks) return ok(true);
  navigator.locks.request('recording', { ifAvailable: true }, (l) => {
    ok(!!l);
    return l && new Promise((r) => { release = r; });
  });
});
async function start(resume) {
  if (watch != null) return;
  if (!navigator.geolocation) { status = 'This browser has no GPS access'; return drawNow(); }
  if (!(await claim())) { status = 'Already recording in another window'; return drawNow(); }
  // Reopening within three hours carries on the same recording.
  if (!(resume && anchor?.s === state.session && Date.now() - anchor.last < 3 * 3600e3)) state.session = Date.now();
  state.recording = true;
  status = 'Looking for GPS';
  saveState();
  watch = navigator.geolocation.watchPosition(onFix, onGpsError, { enableHighAccuracy: true, maximumAge: 0, timeout: 30000 });
  keepAwake();
  navigator.storage?.persist?.();
  if (!resume) await show(dayKey(Date.now()));
  drawNow();
}
function stop() {
  if (watch != null) navigator.geolocation.clearWatch(watch);
  watch = null; lastFix = null;
  state.recording = false;
  status = 'Not recording';
  lock?.release(); lock = null;
  release?.(); release = null;
  flush();
  saveState();
  if (anchor) saveDay(anchor.day).then(drawHistory);
  drawAll();
}
document.addEventListener('visibilitychange', () => {
  if (document.visibilityState === 'visible') { keepAwake(); drawNow(); }
  else { flush(); saveState(); }
});

/* ---------- drawing ---------- */
let summary = summarise([]);
function drawMeter() {
  summary = summarise(points, state.modes);
  const tenths = Math.floor((summary.total / per()) * 10 + 1e-6);
  const digits = String(tenths).padStart(4, '0');
  const odo = $('odo');
  if (odo.children.length !== digits.length) {
    odo.replaceChildren(...[...digits].map(() => {
      const drum = el('div', null, 'drum'), strip = el('i');
      for (let n = 0; n < 10; n++) strip.append(el('span', n));
      drum.append(strip);
      return drum;
    }));
    odo.classList.toggle('long', digits.length > 4);
  }
  [...digits].forEach((n, i) => { odo.children[i].firstChild.style.transform = `translateY(${-n * 10}%)`; });
  odo.setAttribute('aria-label', dist(summary.total));
  $('title').textContent = nice(viewing, true);
  $('unit').textContent = state.unit;
  $('unit').setAttribute('aria-label', `Units: ${state.unit}. Change`);
  $('drive').textContent = dist(summary.drive);
  $('walk').textContent = dist(summary.walk);
  $('time').textContent = lasted(summary.driveTime);
  $('darkDist').textContent = dist(summary.total);
}
function drawNow() {
  const fresh = lastFix && Date.now() - lastFix.at < 10000;
  $('status').textContent = live() || state.recording ? status : '';
  $('speed').textContent = state.recording && fresh ? speed(lastFix.v) : '–';
  $('trip').textContent = dist(state.trip);
  $('now').hidden = !live();
  $('back').hidden = live();
  $('go').textContent = state.recording ? 'Stop' : 'Start';
  $('go').classList.toggle('on', state.recording);
  $('dim').hidden = !state.recording;
  if (!state.recording) $('dark').hidden = true;
}

let map, layer, framed = '';
function drawMap() {
  $('map').hidden = !points.length;
  if (!points.length) { framed = ''; return; }
  if (!map) {
    map = L.map('map', { zoomSnap: 0.5 });
    map.attributionControl.setPrefix(false);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a>' }).addTo(map);
    layer = L.layerGroup().addTo(map);
    map.on('dragstart', () => { framed = 'user'; });
  }
  map.invalidateSize();
  layer.clearLayers();
  const line = [], dashes = [];
  points.forEach((p, i) => {
    const prev = points[i - 1], at = [p.lat, p.lon];
    if (!prev || prev.s !== p.s || p.gap) line.push([at]); else line.at(-1).push(at);
    if (p.gap && prev) dashes.push([[prev.lat, prev.lon], at]);
  });
  L.polyline(line, { color: '#fff', weight: 9, opacity: 0.9 }).addTo(layer);
  L.polyline(dashes, { color: '#d4202a', weight: 4, dashArray: '2 9' }).addTo(layer);
  const route = L.polyline(line, { color: '#d4202a', weight: 5 }).addTo(layer);
  for (const s of summary.items.filter((i) => i.type === 'stop')) {
    L.circleMarker([s.lat, s.lon], { radius: 8, color: '#151515', weight: 4, fillColor: '#fff', fillOpacity: 1 })
      .bindTooltip(el('span', placeName(s) ?? `Stopped ${lasted(s.to - s.from)}`)).addTo(layer);
  }
  const end = points.at(-1);
  if (state.recording && live()) L.circleMarker([end.lat, end.lon], { radius: 9, color: '#fff', weight: 3, fillColor: '#1673d1', fillOpacity: 1 }).addTo(layer);
  if (framed !== 'user' || !map._loaded) {
    map.fitBounds(route.getBounds(), { padding: [32, 32], maxZoom: 16, animate: false });
    framed = viewing;
  }
}

const placeAt = (s) => state.places.map((p) => ({ p, d: metres(p, s) })).filter((x) => x.d < 120).sort((a, b) => a.d - b.d)[0]?.p;
const placeName = (s) => placeAt(s)?.name;
async function namePlace(s) {
  const old = placeAt(s);
  const name = await ask('What is this place?', old?.name ?? '');
  if (name == null) return;
  state.places = state.places.filter((p) => p !== old);
  if (name) state.places.push({ name, lat: old?.lat ?? s.lat, lon: old?.lon ?? s.lon });
  saveState();
  drawDay();
}
function drawDay() {
  drawMeter();
  $('empty').hidden = !!points.length;
  $('empty').textContent = live() ? 'Press Start when you set off. Your route and stops will show here.' : 'Nothing recorded on this day.';
  $('timeline').replaceChildren(...summary.items.map((i) => {
    const li = el('li', null, i.type), text = el('div');
    li.append(el('time', clock(i.from)), text);
    if (i.type === 'leg') {
      text.append(el('b', `${i.mode === 'drive' ? 'Drove' : 'On foot'} ${dist(i.d)}`), lasted(i.to - i.from));
      const swap = el('button', i.mode === 'drive' ? 'Was on foot' : 'Was driving');
      swap.onclick = async () => {
        state.modes[i.id] = i.mode === 'drive' ? 'walk' : 'drive';
        saveState(); drawDay();
        await saveDay(viewing); drawHistory();
      };
      li.append(swap);
    } else if (i.type === 'stop') {
      const name = placeName(i);
      text.append(el('b', name ?? 'Stopped'), lasted(i.to - i.from));
      const b = el('button', name ? 'Rename' : 'Name place');
      b.onclick = () => namePlace(i);
      li.append(b);
    } else text.append(`Not recording for ${lasted(i.to - i.from)}`);
    return li;
  }));
  $('estimate').hidden = !summary.estimated;
  $('estimate').textContent = `${dist(summary.estimated)} of this is a straight-line estimate, because GPS was interrupted. The real distance is probably longer.`;
  $('dayActions').hidden = !points.length;
  drawMap();
}
async function drawHistory() {
  const days = (await wait(store('days').getAll())).reverse();
  $('history').hidden = !days.length;
  const most = Math.max(1, ...days.map((d) => d.total));
  const from = new Date(); from.setDate(from.getDate() - 6);
  const week = days.filter((d) => d.day >= dayKey(from));
  const sum = (k) => dist(week.reduce((n, d) => n + d[k], 0));
  $('week').textContent = `${sum('total')} in the last 7 days, ${sum('drive')} of it driving. Black is driving, red is on foot.`
    .replace('Black', matchMedia('(prefers-color-scheme: dark)').matches ? 'White' : 'Black');
  $('days').replaceChildren(...days.map((d) => {
    const li = el('li'), b = el('button'), track = el('span', null, 'track');
    const drive = el('i'), walk = el('i');
    drive.style.width = `${(d.drive / most) * 100}%`;
    walk.style.width = `${((d.total - d.drive) / most) * 100}%`;
    track.append(drive, walk);
    b.append(el('span', nice(d.day)), track, el('b', dist(d.total)));
    if (d.day === viewing) b.setAttribute('aria-current', 'date');
    b.onclick = () => { show(d.day); scrollTo({ top: 0 }); };
    li.append(b);
    return li;
  }));
}
async function show(day) {
  flush();
  const loaded = await pointsOf(day);
  viewing = day;
  points = loaded;
  // Keep the live point shared, so its "still here" time stays current.
  if (anchor && points.at(-1)?.t === anchor.t) points[points.length - 1] = anchor;
  framed = '';
  drawAll();
}
function drawAll() { drawDay(); drawNow(); drawHistory(); }

/* ---------- controls ---------- */
$('go').onclick = () => (state.recording ? stop() : start());
$('back').onclick = () => show(dayKey(Date.now()));
$('unit').onclick = () => { state.unit = state.unit === 'mi' ? 'km' : 'mi'; saveState(); drawAll(); };
$('reset').onclick = () => {
  const was = state.trip;
  state.trip = 0; saveState(); drawNow();
  toast('Trip set to zero', 'Undo', () => { state.trip += was; saveState(); drawNow(); });
};
$('dim').onclick = () => { $('dark').hidden = false; $('dark').focus(); };
$('dark').onclick = () => { $('dark').hidden = true; };
$('gpx').onclick = () => saveFile(`trip-${viewing}.gpx`, gpx(viewing, points), 'application/gpx+xml');
$('del').onclick = async () => {
  if (state.recording && live()) return toast('Stop recording before deleting today');
  if (!(await ask(`Delete everything recorded on ${dateOf(viewing).toLocaleDateString([], { day: 'numeric', month: 'long' })}? This cannot be undone.`, null, 'Delete'))) return;
  const tx = db.transaction(['points', 'days'], 'readwrite');
  for (const p of points) tx.objectStore('points').delete(p.t);
  tx.objectStore('days').delete(viewing);
  await new Promise((ok, no) => { tx.oncomplete = ok; tx.onerror = () => no(tx.error); });
  if (!state.recording) anchor = null;
  await show(dayKey(Date.now()));
};
$('backup').onclick = async () => {
  flush();
  const data = { app: 'trip-meter', version: 1, places: state.places, modes: state.modes, points: await wait(store('points').getAll()) };
  saveFile(`trip-meter-${dayKey(Date.now())}.json`, JSON.stringify(data), 'application/json');
};
$('restore').onclick = () => (state.recording ? toast('Stop recording before restoring') : $('file').click());
$('file').onchange = async () => {
  try {
    const data = JSON.parse(await $('file').files[0].text());
    const ok = (p) => [p.t, p.last, p.lat, p.lon, p.d, p.v, p.s].every(Number.isFinite) && /^\d{4}-\d\d-\d\d$/.test(p.day);
    if (data.app !== 'trip-meter' || !data.points.every(ok)) throw new Error();
    const tx = db.transaction('points', 'readwrite');
    for (const p of data.points) tx.objectStore('points').put(p);
    await new Promise((yes, no) => { tx.oncomplete = yes; tx.onerror = () => no(tx.error); });
    for (const p of data.places ?? []) if (typeof p.name === 'string' && !placeAt(p)) state.places.push({ name: p.name, lat: +p.lat, lon: +p.lon });
    Object.assign(state.modes, data.modes);
    await saveState();
    for (const day of new Set(data.points.map((p) => p.day))) await saveDay(day);
    await show(viewing);
    toast('Backup restored');
  } catch { toast('That file is not a Trip meter backup'); }
  $('file').value = '';
};

/* ---------- start up ---------- */
if (points.length && anchor?.t === points.at(-1).t) points[points.length - 1] = anchor;
if (anchor) await saveDay(anchor.day);
drawAll();
if (state.recording) start(true);
let today = dayKey(Date.now());
setInterval(() => {
  const now = dayKey(Date.now());
  if (now !== today && !state.recording && viewing === today) show(now);
  today = now;
  drawNow();
}, 3000);
// Stops grow while you are parked, so refresh the timeline now and then.
setInterval(() => { if (state.recording && live() && document.visibilityState === 'visible' && !document.activeElement?.closest('#timeline')) drawDay(); }, 60000);
navigator.serviceWorker?.register('sw.js');
