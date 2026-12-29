'use strict';

const $ = (id) => document.getElementById(id);
const LINK = /^https?:\/\/\S+$/i;
const ERRORS = {
  locked: 'Too many wrong codes. Try again in 10 minutes.',
  wrong_code: 'That code is not right. Open PasteTV on the TV to see the code, it may have changed.',
  field_closed: 'Open a text box on the TV first.',
  no_remote: 'The TV did not take that key. Is PasteTV the chosen keyboard on the TV?',
  not_a_link: 'Only links that start with http:// or https:// can be opened.',
  no_app: 'The TV has no app that can open this link.',
  needs_permission: 'Allow "Open on TV" in the PasteTV app on the TV first.',
  offline: 'Cannot reach the TV. Is it on, and on the same Wi-Fi?',
};

let token = load('token');
let field = null;      // text box now open on the TV
let liveField = null;  // text box that the Type tab is writing to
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
  field = state.field;
  // Another text box was opened: what is written here belongs to the old one.
  if (liveField !== null && field !== liveField) { liveField = null; $('live').value = ''; }
  else if (liveField === null && field !== null && $('live').value && !$('type').hidden) sendLive();
  $('live-hint').textContent = !state.keyboard ? 'Choose PasteTV as the keyboard on the TV to use this.'
    : field === null ? 'Open a text box on the TV to start.'
    : state.keysOnly ? "Open the app's search on the TV, then type here. Apps like this take English letters and numbers."
    : 'Writing on the TV.';
  $('youtube').hidden = !/youtube|smarttube/.test(state.app);

  const received = JSON.stringify(state.fromTv);
  if (received !== shownFromTv) {
    const latest = state.fromTv[0]?.id ?? 0;
    if (shownFromTv && latest > lastFromTv && $('received').hidden) say('New text from your TV', true);
    lastFromTv = Math.max(lastFromTv, latest);
    shownFromTv = received;
    $('none-tv').hidden = state.fromTv.length > 0;
    $('received-clear').hidden = state.fromTv.length === 0;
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
    if (LINK.test(clip.text.trim())) row.append(button('Open on TV', () => open(clip.text), 'tint'));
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
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  svg.setAttribute('class', 'icon');
  const use = document.createElementNS('http://www.w3.org/2000/svg', 'use');
  use.setAttribute('href', '#i-trash');
  svg.append(use);
  b.append(svg);
  return b;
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

async function open(url) {
  try { await api('open', { url }); say('Opened on the TV', true); } catch (error) { fail(error); }
}

// Paste tab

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
  if (!token || $('paste').hidden || e.target.matches('textarea, input')) return;
  $('text').value = e.clipboardData.getData('text');
  $('auto').checked ? send() : $('text').focus();
});
$('clear-all').addEventListener('click', () => change('clips/delete', { all: true }));
$('private').addEventListener('change', () => { $('private-note').hidden = !$('private').checked; });
$('received-clear').addEventListener('click', () => change('from-tv/delete', { all: true }));
$('auto').checked = load('auto') !== 'off';
$('auto').addEventListener('change', () => save('auto', $('auto').checked ? 'on' : 'off'));

// Type tab: one request at a time, always with the newest text, so letters never arrive out of order.

let sending = false;
let waiting = false;

async function sendLive() {
  if (sending) { waiting = true; return; }
  if (field === null) return;
  sending = true;
  try {
    do {
      waiting = false;
      const target = field;
      await api('type', { field: target, text: $('live').value });
      liveField = target;
    } while (waiting && field !== null);
    say('');
  } catch (error) {
    if (error.message === 'field_closed') refresh(); else fail(error);
  } finally { sending = false; }
}

async function liveAction(action) {
  while (sending) await new Promise((r) => setTimeout(r, 20));
  try { await api('action', { action }); $('live').value = ''; say(''); } catch (error) { fail(error); }
}

// Opening the results directly works in every language, also where the app takes only English letters.
$('youtube').addEventListener('click', async () => {
  const words = $('live').value.trim();
  if (!words) { $('live').focus(); return; }
  await open('https://www.youtube.com/results?search_query=' + encodeURIComponent(words));
});

$('live').addEventListener('input', sendLive);
$('live').addEventListener('keydown', (e) => {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); liveAction('enter'); }
});
$('live-enter').addEventListener('click', () => liveAction('enter'));
$('live-clear').addEventListener('click', () => liveAction('clear'));

// Remote tab: a key repeats while it is held, but only the arrows and volume.

const REPEATS = /^(up|down|left|right|volume_up|volume_down)$/;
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

const TABS = ['paste', 'type', 'remote', 'received'];
for (const name of TABS) {
  $('tab-' + name).addEventListener('click', () => {
    for (const other of TABS) {
      $(other).hidden = other !== name;
      $('tab-' + other).setAttribute('aria-selected', String(other === name));
    }
    scrollTo(0, 0);
    if (name === 'type') $('live').focus();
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
setInterval(() => { if (!document.hidden) refresh(); }, 1500);
document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
