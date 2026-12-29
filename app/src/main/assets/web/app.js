'use strict';

const $ = (id) => document.getElementById(id);
const ERRORS = {
  pairing_closed: 'Open PasteTV on the TV first, then enter the code.',
  wrong_code: 'That code is not right. Check the TV, the code may have changed.',
  field_closed: 'Open a text box on the TV first.',
  not_a_link: 'Only links that start with http:// or https:// can be opened.',
  no_app: 'The TV has no app that can open this link.',
  needs_permission: 'Allow "Open on TV" in the PasteTV app on the TV first.',
  offline: 'Cannot reach the TV. Is it on, and on the same Wi-Fi?',
};

let token = load('token');
let field = null;      // text box now open on the TV
let liveField = null;  // text box that the Type tab is writing to
let shownClips = '';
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
  if (good) messageTimer = setTimeout(() => { $('message').textContent = ''; }, 2500);
}

function fail(error) {
  if (error.message === 'not_paired') return;
  say(ERRORS[error.message] || (error.message === 'too_long' ? 'That text is too long.' : 'Something went wrong. Try again.'));
}

function online(yes) {
  $('status').textContent = yes ? 'Connected' : 'Not connected';
  $('status').className = yes ? 'on' : '';
}

// Pairing

function showPairing() {
  $('app').hidden = true;
  $('pair').hidden = false;
  $('status').textContent = 'Not paired';
  $('status').className = '';
}

async function pair(code) {
  const system = /Android|iPhone|iPad|Mac|Windows|Linux/.exec(navigator.userAgent);
  try {
    token = (await api('pair', { code, name: system ? system[0] : 'Browser' })).token;
    save('token', token);
    $('pair').hidden = true;
    say('');
    refresh();
  } catch (error) { fail(error); }
}

$('pair').addEventListener('submit', (e) => { e.preventDefault(); pair($('code').value); });

// State

function show(state) {
  online(true);
  $('tv').textContent = state.name;
  $('app').hidden = false;
  field = state.field;
  // Another text box was opened: what is written here belongs to the old one.
  if (liveField !== null && field !== liveField) { liveField = null; $('live').value = ''; }
  else if (liveField === null && field !== null && $('live').value && !$('type').hidden) sendLive();
  $('live-hint').textContent = !state.keyboard ? 'Choose PasteTV as the keyboard on the TV to use this.'
    : field === null ? 'Open a text box on the TV to start.' : 'Writing on the TV.';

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
    if (/^https?:\/\/\S+$/i.test(clip.text.trim())) row.append(button('Open on TV', () => open(clip.text)));
    if (i > 0) row.append(button('Move to top', () => change('clips/top', { id: clip.id })));
    row.append(button('Delete', () => change('clips/delete', { id: clip.id })));
    item.append(text, row);
    return item;
  }));
}

function button(label, click) {
  const b = document.createElement('button');
  b.textContent = label;
  b.addEventListener('click', click);
  return b;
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

$('live').addEventListener('input', sendLive);
$('live').addEventListener('keydown', (e) => {
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) { e.preventDefault(); liveAction('enter'); }
});
$('live-enter').addEventListener('click', () => liveAction('enter'));
$('live-clear').addEventListener('click', () => liveAction('clear'));

for (const name of ['paste', 'type']) {
  $('tab-' + name).addEventListener('click', () => {
    for (const other of ['paste', 'type']) {
      $(other).hidden = other !== name;
      $('tab-' + other).setAttribute('aria-selected', String(other === name));
    }
    $(name === 'paste' ? 'text' : 'live').focus();
  });
}

// Start. The QR code carries the pairing code after "#", which browsers never send over the network.

const scanned = /^#(\d{6})$/.exec(location.hash);
if (location.hash) history.replaceState(null, '', '/');
if (token) refresh(); else { showPairing(); if (scanned) pair(scanned[1]); }
setInterval(() => { if (!document.hidden) refresh(); }, 1500);
document.addEventListener('visibilitychange', () => { if (!document.hidden) refresh(); });
