'use strict';

const $ = (id) => document.getElementById(id);
const LINK = /^https?:\/\/\S+$/i;
const ERRORS = {
  locked: 'Too many wrong codes. Try again in 10 minutes.',
  wrong_code: 'That code is not right. Open PasteTV on the TV to see the code, it may have changed.',
  field_closed: 'Open a text box or a search on the TV first.',
  no_remote: 'The TV did not take that key. Is PasteTV the chosen keyboard on the TV?',
  not_a_link: 'Only links that start with http:// or https:// can be opened.',
  no_app: 'The TV has no app that can open this.',
  needs_permission: 'Allow "Open on TV" in the PasteTV app on the TV first.',
  offline: 'Cannot reach the TV. Is it on, and on the same Wi-Fi?',
};

let token = load('token');
let tv = {};           // the last state from the TV
let shownClips = '';
let shownFromTv = '';
let lastFromTv = 0;
let newest = 0;
let messageTimer;

function load(key) { try { return localStorage.getItem(key); } catch { return null; } }
function save(key, value) {
  try { value === null ? localStorage.removeItem(key) : localStorage.setItem(key, value); } catch { /* private window */ }
}

async function api(path, body) {
  const headers = { 'X-PasteTV': '1' };
  if (token) headers.Authorization = 'Bearer ' + token;
  if (body) headers['Content-Type'] = 'application/json';
  let response, data;
  try {
    response = await fetch('/api/' + path, {
      method: body ? 'POST' : 'GET', headers, body: body && JSON.stringify(body), signal: AbortSignal.timeout(6000),
    });
    data = await response.json();
  } catch {
    if (response && !response.ok) throw new Error(response.status === 413 ? 'too_long' : 'failed');
    throw new Error('offline');
  }
  if (response.ok) return data;
  if (response.status === 401) { token = null; save('token', null); showPairing(); }
  throw new Error(data.error);
}

function say(text, good) {
  clearTimeout(messageTimer);
  $('message').textContent = text;
  $('message').className = good ? 'good' : '';
  messageTimer = setTimeout(() => { $('message').textContent = ''; }, good ? 2500 : 6000);
}

function fail(error) {
  if (error.message === 'not_paired') return;
  say(ERRORS[error.message] || (error.message === 'too_long' ? 'That text is too long.' : 'Something went wrong. Try again.'));
}

function online(yes) {
  $('status').textContent = yes ? 'Connected' : 'Not connected';
  $('status').className = yes ? 'status on' : 'status';
}

// Pairing

function showPairing() {
  $('app').hidden = true;
  $('tabs').hidden = true;
  $('dock').hidden = true;
  $('pair').hidden = false;
  $('status').textContent = 'Not paired';
  $('status').className = 'status';
}

async function pair(code) {
  const system = /Android|iPhone|iPad|Mac|Windows|Linux/.exec(navigator.userAgent);
  try {
    token = (await api('pair', { code, name: system ? system[0] : 'Browser' })).token;
    save('token', token);
    $('pair').hidden = true;
    say('');
    await refresh();
  } catch (error) { fail(error); }
}

$('pair').addEventListener('submit', (e) => { e.preventDefault(); pair($('code').value); });

// State

function show(state) {
  online(true);
  $('tv').textContent = state.name;
  $('app').hidden = false;
  $('tabs').hidden = false;
  $('dock').hidden = $('remote').hidden || !$('all-apps').hidden;
  tv = state;
  showBar();
  if (!apps.length) loadApps();

  const received = JSON.stringify(state.fromTv);
  if (received !== shownFromTv) {
    const latest = state.fromTv[0]?.id ?? 0;
    if (shownFromTv && latest > lastFromTv && $('clipboard').hidden) say('New text from your TV', true);
    lastFromTv = Math.max(lastFromTv, latest);
    shownFromTv = received;
    $('from').hidden = state.fromTv.length === 0;
    $('count').hidden = state.fromTv.length === 0;
    $('count').textContent = state.fromTv.length;
    $('from-tv').replaceChildren(...state.fromTv.map((clip) => {
      const item = document.createElement('li');
      const text = document.createElement('p');
      text.textContent = clip.text;
      const row = document.createElement('div');
      row.className = 'actions';
      row.append(button('Copy', () => copy(clip.text), 'tint'));
      if (LINK.test(clip.text.trim())) row.append(link(clip.text.trim()));
      row.append(trash(() => change('from-tv/delete', { id: clip.id })));
      item.append(text, row);
      return item;
    }));
  }

  const key = JSON.stringify(state.clips);
  if (key === shownClips) return;
  shownClips = key;
  $('none').hidden = state.clips.length > 0;
  $('clear-all').hidden = state.clips.length === 0;
  $('clips').replaceChildren(...state.clips.map((clip, i) => {
    const item = document.createElement('li');
    const text = document.createElement('p');
    text.textContent = clip.private ? 'Private text' : clip.text;
    const row = document.createElement('div');
    row.className = 'actions';
    if (LINK.test(clip.text.trim())) row.append(button('Open on TV', () => openLink(clip.text), 'tint'));
    if (i > 0) row.append(button('Send again', () => change('clips/top', { id: clip.id }, 'Sent. Press OK on the TV to paste.')));
    row.append(trash(() => change('clips/delete', { id: clip.id })));
    item.append(text, row);
    if (clip.id > newest && newest) item.className = 'new';
    return item;
  }));
  newest = Math.max(1, newest, ...state.clips.map((c) => c.id));
}

function trash(click) {
  const b = button('', click, 'round');
  b.setAttribute('aria-label', 'Delete');
  b.append(icon('trash'));
  return b;
}

function icon(name) {
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('class', 'icon');
  svg.setAttribute('aria-hidden', 'true');
  const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
  use.setAttribute('href', '#i-' + name);
  svg.append(use);
  return svg;
}

function button(label, click, style = '') {
  const b = document.createElement('button');
  b.textContent = label;
  b.className = style;
  b.addEventListener('click', click);
  return b;
}

function link(url) {
  const a = document.createElement('a');
  a.textContent = 'Open here';
  a.className = 'button';
  a.href = url;
  a.target = '_blank';
  a.rel = 'noopener noreferrer';
  return a;
}

// The clipboard API needs HTTPS, which a home address cannot have, so use the older way.
function copy(text) {
  const box = document.createElement('textarea');
  box.value = text;
  box.readOnly = true;
  box.className = 'offscreen';
  document.body.append(box);
  box.focus();
  box.setSelectionRange(0, text.length);
  const done = document.execCommand('copy');
  box.remove();
  say(done ? 'Copied' : 'Could not copy. Press and hold the text instead.', done);
}

async function refresh() {
  if (!token) return;
  try { show(await api('state')); } catch (error) { if (error.message === 'offline') online(false); }
}

async function change(path, body, done) {
  try { show(await api(path, body)); say(done || '', true); return true; } catch (error) { fail(error); return false; }
}

async function openLink(url) {
  try { await api('open', { url }); say('Opened on the TV', true); } catch (error) { fail(error); }
}

// Clipboard tab

async function send() {
  const text = $('text').value;
  if (!text.trim()) return;
  if (await change('clips', { text, private: $('private').checked }, 'Sent. Press OK on the TV to paste.')) {
    if ($('text').value === text) $('text').value = '';
  }
}

$('send').addEventListener('click', send);
$('text').addEventListener('paste', () => {
  // Only when the box was empty: otherwise the person is still putting a text together.
  if ($('auto').checked && !$('text').value) setTimeout(send);
});
// On a computer, Ctrl+V works anywhere on the page.
document.addEventListener('paste', (e) => {
  if (!token || e.target.matches('textarea, input')) return;
  $('text').value = e.clipboardData.getData('text');
  $('auto').checked ? send() : $('text').focus();
});
$('clear-all').addEventListener('click', () => change('clips/delete', { all: true }));
$('private').addEventListener('change', () => { $('private-note').hidden = !$('private').checked; });
$('received-clear').addEventListener('click', () => change('from-tv/delete', { all: true }));
$('auto').checked = load('auto') !== 'off';
$('auto').addEventListener('change', () => save('auto', $('auto').checked ? 'on' : 'off'));

// Search bar. What it does depends on the TV:
// "box": a text box is open, the bar shows and changes its text.
// "youtube": YouTube or no other app is open, the bar searches YouTube.
// "keys": an app with its own on-screen keyboard, letters are sent as key presses.

const YOUTUBE = /^com\.google\.android\.youtube\.tv$|smarttube/;
const live = $('live');
let barKey = '';       // what the bar is writing to now
let typedAt = 0;
let sending = false;
let waiting = false;
let searchTimer;
let searched = '';

function mode() {
  if (tv.field != null && !tv.keysOnly) return 'box';
  if (tv.field == null || YOUTUBE.test(tv.app) || !apps.some((a) => a.id === tv.app)) return 'youtube';
  return 'keys';
}

function showBar() {
  const now = mode();
  const key = now === 'youtube' ? now : `${now} ${tv.app} ${tv.field}`;
  if (key !== barKey) {
    barKey = key;
    typedAt = 0;
    searched = '';
    clearTimeout(searchTimer);
    live.value = '';
  }
  // The text in the box may also change on the TV, but never overwrite what is being typed here.
  if (now === 'box' && tv.text != null && !sending && Date.now() - typedAt > 2500 && live.value !== tv.text) live.value = tv.text;
  const name = apps.find((a) => a.id === tv.app)?.name;
  live.placeholder = !tv.keyboard ? 'Choose PasteTV as the TV keyboard' : now === 'box' ? 'Type on the TV' : now === 'youtube' ? 'Search YouTube' : `Type in ${name}`;
  live.enterKeyHint = now === 'box' ? 'go' : 'search';
  $('bar').classList.toggle('ready', now === 'box');
  $('live-clear').hidden = !live.value;
  $('live-delete').hidden = now !== 'keys' || Boolean(live.value);
  showRecent();
}

// One request at a time, always with the newest text, so letters never arrive out of order.
async function sendLive() {
  if (sending) { waiting = true; return; }
  sending = true;
  try {
    do {
      waiting = false;
      await api('type', { field: tv.field, text: live.value, replace: mode() === 'box' });
    } while (waiting && tv.field != null);
    say('');
  } catch (error) {
    if (error.message === 'field_closed') refresh(); else fail(error);
  } finally { sending = false; }
}

/** Opens the results directly: this replaces any older search text on the TV and works in every language. */
async function search(words) {
  clearTimeout(searchTimer);
  if (words === searched) return true;
  searched = words;
  try {
    await api('open', { url: 'https://www.youtube.com/results?search_query=' + encodeURIComponent(words) });
    say('');
    return true;
  } catch (error) { searched = ''; fail(error); return false; }
}

live.addEventListener('input', () => {
  typedAt = Date.now();
  showBar();
  if (mode() !== 'youtube') { sendLive(); return; }
  clearTimeout(searchTimer);
  const words = live.value.trim();
  // Results follow the typing only when YouTube is already open, so nothing else is interrupted.
  if (YOUTUBE.test(tv.app) && words.length > 1 && !LINK.test(words)) searchTimer = setTimeout(() => search(words), 700);
});

async function submit() {
  const words = live.value.trim();
  if (mode() === 'youtube') {
    if (!words) return;
    if (LINK.test(words)) { openLink(words); live.blur(); return; }
    live.blur();
    if (await search(words)) remember(words);
    return;
  }
  while (sending) await new Promise((r) => setTimeout(r, 20));
  try { await api('action', { action: 'enter' }); live.blur(); say(''); } catch (error) { fail(error); }
}

$('bar').addEventListener('submit', (e) => { e.preventDefault(); submit(); });

$('live-clear').addEventListener('click', async () => {
  const now = mode();
  live.value = '';
  typedAt = Date.now();
  showBar();
  if (now === 'youtube') { if (YOUTUBE.test(tv.app)) search(''); return; }
  while (sending) await new Promise((r) => setTimeout(r, 20));
  try { await api('action', { action: 'clear' }); say(''); } catch (error) { fail(error); }
});

// Recent YouTube searches, kept only in this browser.

function list(key) { try { return JSON.parse(load(key)) || []; } catch { return []; } }

function remember(words) {
  save('recent', JSON.stringify([words, ...list('recent').filter((w) => w !== words)].slice(0, 8)));
  showRecent();
}

let shownRecent = '';
function showRecent() {
  const words = mode() === 'youtube' ? list('recent') : [];
  $('recent').classList.toggle('none', !words.length);
  if (shownRecent === words.join('\n')) return;
  shownRecent = words.join('\n');
  $('recent-list').replaceChildren(...words.map((w) => {
    const b = button('', () => { live.value = w; submit(); }, 'recent');
    const text = document.createElement('span');
    text.textContent = w;
    b.append(icon('clock'), text);
    return b;
  }));
}
$('recent-clear').addEventListener('click', () => { save('recent', null); showRecent(); });

// While typing on a phone, the arrows sit between the bar and the phone's keyboard.

const touch = matchMedia('(pointer: coarse)');
let keyboardUp = false;

function layout() {
  const v = window.visualViewport;
  const covered = v ? Math.max(0, Math.round(innerHeight - v.height - v.offsetTop)) : 0;
  document.documentElement.style.setProperty('--covered', covered + 'px');
  // Android can close its keyboard without leaving the box.
  if (keyboardUp && covered < 60 && document.activeElement === live) live.blur();
  keyboardUp = covered > 120;
}
window.visualViewport?.addEventListener('resize', layout);
window.visualViewport?.addEventListener('scroll', layout);

live.addEventListener('focus', () => { if (touch.matches) { document.body.classList.add('typing'); showApps(false); scrollTo(0, 0); } });
live.addEventListener('blur', () => document.body.classList.remove('typing'));
// Buttons near the keyboard must not close it.
for (const area of [$('dock'), $('recent')]) {
  area.addEventListener('mousedown', (e) => { if (e.target !== live) e.preventDefault(); });
}

// Microphone. Browsers allow it only on HTTPS pages, so the website listens in a small window and sends the words here.

let micWindow = null;
let before = '';

function keyboardMic() {
  live.focus();
  say('Use the microphone on your phone\'s keyboard.', true);
}

$('mic').addEventListener('click', () => {
  before = mode() === 'box' && live.value ? live.value.trimEnd() + ' ' : '';
  micWindow = tv.site ? window.open(`${tv.site}/mic.html#${location.origin}`, 'pastetv-mic', 'popup,width=420,height=600') : null;
  if (!micWindow) keyboardMic();
});

addEventListener('message', (e) => {
  if (!micWindow || e.source !== micWindow || e.origin !== tv.site) return;
  if (e.data?.pastetv === 'no-mic') { micWindow = null; keyboardMic(); return; }
  if (e.data?.pastetv !== 'words' || typeof e.data.text !== 'string') return;
  micWindow = null;
  live.value = before + e.data.text.trim().slice(0, 500);
  typedAt = Date.now();
  showBar();
  if (mode() === 'youtube') submit(); else sendLive();
});

// Apps on the TV

const FIRST = ['com.google.android.youtube.tv', 'in.startv.hotstar', 'com.netflix.ninja', 'com.amazon.amazonvideo.livingroom', 'com.sonyliv', 'com.graymatrix.did'];
let apps = [];
let loading = false;
let editing = false;

async function loadApps() {
  if (loading) return;
  loading = true;
  try {
    const found = (await api('apps')).apps;
    const known = new Map(apps.map((a) => [a.id, a]));
    apps = found.map((a) => ({ ...known.get(a.id), ...a }));
    drawApps();
    showBar();
    const missing = apps.filter((a) => !a.picture);
    await Promise.all([0, 1, 2].map(async () => {
      for (let a; (a = missing.shift());) { a.picture = await picture(a.id); drawApps(); }
    }));
  } catch { /* tried again with the next state */ } finally { loading = false; }
}

async function picture(id) {
  try {
    const response = await fetch('/api/apps/picture/' + encodeURIComponent(id), { headers: { 'X-PasteTV': '1', Authorization: 'Bearer ' + token } });
    return response.ok ? URL.createObjectURL(await response.blob()) : '';
  } catch { return ''; }
}

function favourites() { return load('apps') === null ? FIRST : list('apps'); }

function drawApps() {
  const first = favourites();
  const rank = (a) => { const i = first.indexOf(a.id); return i < 0 ? first.length : i; };
  apps.sort((a, b) => rank(a) - rank(b));
  const some = apps.filter((a) => first.includes(a.id));
  $('row').replaceChildren(...(some.length ? some : apps.slice(0, 6)).map((a) => tile(a, false)));
  $('grid').replaceChildren(...apps.map((a) => tile(a, editing)));
  $('show-apps').hidden = !apps.length;
}

function tile(app, choose) {
  const b = button('', () => (choose ? toggle(app.id) : openApp(app)), 'app');
  b.setAttribute('aria-label', app.name);
  b.dataset.app = app.id;
  if (app.picture) {
    const image = document.createElement('img');
    image.src = app.picture;
    image.alt = '';
    b.append(image);
  } else b.textContent = app.name;
  if (choose) b.setAttribute('aria-pressed', String(favourites().includes(app.id)));
  return b;
}

function toggle(id) {
  const now = favourites().filter((f) => apps.some((a) => a.id === f));
  save('apps', JSON.stringify(now.includes(id) ? now.filter((f) => f !== id) : [...now, id]));
  for (const b of $('grid').children) if (b.dataset.app === id) b.setAttribute('aria-pressed', String(!now.includes(id)));
}

async function openApp(app) {
  navigator.vibrate?.(8);
  try { await api('apps/open', { id: app.id }); say(`Opening ${app.name}`, true); showApps(false); setTimeout(refresh, 700); } catch (error) { fail(error); }
}

function showApps(yes) {
  editing = false;
  $('edit-hint').hidden = true;
  $('edit-apps').hidden = false;
  $('all-apps').hidden = !yes;
  $('controls').hidden = yes;
  $('dock').hidden = yes || $('remote').hidden;
  drawApps();
  scrollTo(0, 0);
}
$('show-apps').addEventListener('click', () => showApps(true));
$('hide-apps').addEventListener('click', () => showApps(false));
$('edit-apps').addEventListener('click', () => { editing = true; $('edit-hint').hidden = false; $('edit-apps').hidden = true; drawApps(); });

// Remote tab: a key repeats while it is held, but only the arrows and volume.

const REPEATS = /^(up|down|left|right|volume_up|volume_down|delete)$/;
let held = 0;

async function press(key) {
  try { await api('key', { key }); } catch (error) { fail(error); return false; }
  return true;
}

for (const b of document.querySelectorAll('[data-key]')) {
  const key = b.dataset.key;
  const release = () => { held++; };
  b.addEventListener('pointerdown', async (e) => {
    if (e.button) return;
    b.setPointerCapture(e.pointerId);
    navigator.vibrate?.(8);
    const mine = ++held;
    const started = Date.now();
    if (!await press(key) || !REPEATS.test(key)) return;
    await new Promise((r) => setTimeout(r, Math.max(0, 400 - (Date.now() - started))));
    while (held === mine && await press(key)) await new Promise((r) => setTimeout(r, 90));
  });
  for (const end of ['pointerup', 'pointercancel', 'lostpointercapture']) b.addEventListener(end, release);
  b.addEventListener('contextmenu', (e) => e.preventDefault());
  // Keyboard and screen reader users send a click without a pointer.
  b.addEventListener('click', (e) => { if (e.detail === 0) press(key); });
}

const TABS = ['remote', 'clipboard'];
for (const name of TABS) {
  $('tab-' + name).addEventListener('click', () => {
    for (const other of TABS) {
      $(other).hidden = other !== name;
      $('tab-' + other).setAttribute('aria-selected', String(other === name));
    }
    showApps(false);
  });
}

// Start. The website and the QR code pass the code after "#", which browsers never send over the network.

const scanned = /^#([A-Za-z0-9]{8})$/.exec(location.hash);
if (location.hash) history.replaceState(null, '', '/');

async function start() {
  if (token) await refresh(); else showPairing();
  // Also after a wrong or old token: refresh() has cleared it.
  if (!token && scanned) await pair(scanned[1]);
}

start();
layout();
setInterval(() => { if (!document.hidden) refresh(); }, 1500);
document.addEventListener('visibilitychange', () => { if (!document.hidden) { refresh(); if (apps.length) loadApps(); } });
