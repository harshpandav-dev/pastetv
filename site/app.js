// Saved TVs live only in this browser: [{ code, name, address }]

const ALPHABET = /^[2-9A-HJKMNP-Z]{8}$/;

export const clean = (code) => code.toUpperCase().replace(/[^A-Z0-9]/g, '');

/** Must match Directory.idFor() in the TV app. The website only ever sees this id, not the code. */
export async function idFor(code) {
  const bytes = (s) => new TextEncoder().encode(s);
  const key = await crypto.subtle.importKey('raw', bytes(code), 'PBKDF2', false, ['deriveBits']);
  const bits = await crypto.subtle.deriveBits(
    { name: 'PBKDF2', hash: 'SHA-256', salt: bytes('pastetv-directory-v1'), iterations: 100000 }, key, 256);
  return Array.from(new Uint8Array(bits), (b) => b.toString(16).padStart(2, '0')).join('');
}

/** Reads "#CODE/Name" from the QR code. */
export function scanned(hash) {
  const [code, name = ''] = hash.replace(/^#/, '').split('/');
  if (!ALPHABET.test(clean(code))) return null;
  let text = '';
  try { text = decodeURIComponent(name); } catch { /* damaged link: no name */ }
  return { code: clean(code), name: text.trim().slice(0, 40) };
}

if (typeof document !== 'undefined') start();

function start() {
  const $ = (id) => document.getElementById(id);
  let tvs = [];
  try { tvs = JSON.parse(localStorage.getItem('tvs')) || []; } catch { /* nothing saved */ }

  const save = () => {
    try { localStorage.setItem('tvs', JSON.stringify(tvs)); } catch { /* private window */ }
    show();
  };
  const say = (text) => { $('message').textContent = text; };

  let editing = null;
  let installer = null; // Chrome's install offer; Safari has none, so it gets the home screen tip

  function element(tag, className, ...children) {
    const e = document.createElement(tag);
    e.className = className;
    e.append(...children);
    return e;
  }

  function button(className, click, ...children) {
    const b = element('button', className, ...children);
    b.type = 'button';
    b.addEventListener('click', () => click(b));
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

  function card(tv) {
    const text = element('span', '', element('strong', '', tv.name), element('small', '', 'Tap to open'));
    const main = button('tv-open', (b) => open(tv, b), element('span', 'badge-icon', icon('tv')), text, icon('next'));
    const edit = button('tv-edit', () => { editing = editing === tv ? null : tv; show(); }, editing === tv ? 'Done' : 'Edit');
    edit.setAttribute('aria-label', `${editing === tv ? 'Finish editing' : 'Edit'} ${tv.name}`);
    const parts = [element('div', 'tv-card', main, edit)];
    if (editing === tv) {
      parts.push(element('div', 'actions', button('', () => {
        const next = prompt('Name of this TV', tv.name)?.trim().slice(0, 40);
        if (next) { tv.name = next; editing = null; save(); }
      }, 'Rename'), button('', () => {
        if (confirm(`Remove ${tv.name} from this device?`)) { tvs = tvs.filter((t) => t !== tv); editing = null; save(); }
      }, 'Remove')));
    }
    return parts;
  }

  function show() {
    const none = tvs.length === 0;
    $('saved').hidden = none;
    $('add').hidden = !none;
    $('lead').hidden = !none;
    $('show-add').hidden = false;
    $('tip').hidden = none || Boolean(installer) || matchMedia('(display-mode: standalone)').matches;
    $('tvs').replaceChildren(...tvs.flatMap(card));
  }

  /** Adds the TV, or updates the saved one with the same code. */
  function add({ code, name }) {
    let tv = tvs.find((t) => t.code === code);
    if (!tv) tvs.push(tv = { code, name: name || 'My TV' });
    else if (name) tv.name = name;
    save();
    return tv;
  }

  async function open(tv, pressed) {
    say('');
    const label = pressed?.querySelector('small');
    if (pressed) { pressed.disabled = true; label.textContent = 'Opening'; }
    try {
      const response = await fetch('/api/tv?id=' + await idFor(tv.code), { signal: AbortSignal.timeout(8000) });
      if (response.status === 404) {
        say('No TV uses this code now. Open PasteTV on the TV and check the code.');
        return;
      }
      if (!response.ok) throw new Error('lookup');
      tv.address = (await response.json()).address;
      save();
    } catch {
      // The lookup is down: the last known address is usually still right.
      if (!tv.address) { say('Could not find the TV right now. Try again in a moment.'); return; }
    } finally {
      if (pressed?.isConnected) { pressed.disabled = false; label.textContent = 'Tap to open'; }
    }
    location.href = `${tv.address}/#${tv.code}`;
  }

  addEventListener('beforeinstallprompt', (e) => {
    e.preventDefault();
    installer = e;
    $('install').hidden = false;
    show();
  });
  addEventListener('appinstalled', () => { installer = null; $('install').hidden = true; });
  $('install').addEventListener('click', async () => {
    const offer = installer;
    installer = null;
    $('install').hidden = true;
    await offer?.prompt();
  });

  $('add').addEventListener('submit', (e) => {
    e.preventDefault();
    const code = clean($('code').value);
    if (!ALPHABET.test(code)) { say('The code has 8 letters and numbers, like K7MP-4XQ9.'); return; }
    const tv = add({ code, name: $('name').value.trim() });
    e.target.reset();
    open(tv);
  });
  $('show-add').addEventListener('click', () => {
    $('add').hidden = false;
    $('show-add').hidden = true;
    $('code').focus();
  });
  // Coming back with the Back button restores the old page, with its button still disabled.
  addEventListener('pageshow', (e) => { if (e.persisted) show(); });

  show();
  const fromQr = scanned(location.hash);
  if (location.hash) history.replaceState(null, '', '/');
  if (fromQr) open(add(fromQr));
}
