// Listens once and hands the words to the TV page that opened this window.
// The TV page is plain HTTP on the home network, where browsers do not allow the microphone.
import { isHomeAddress } from './home.js';

const LANGUAGES = ['en-IN', 'hi-IN', 'en-US', 'en-GB', 'bn-IN', 'gu-IN', 'mr-IN', 'pa-IN', 'ta-IN', 'te-IN', 'ur-PK', 'ar-SA', 'de-DE', 'es-ES', 'es-MX', 'fr-FR', 'id-ID', 'it-IT', 'ja-JP', 'ko-KR', 'pt-BR', 'ru-RU', 'tr-TR', 'zh-CN'];
const PROBLEMS = {
  'not-allowed': 'Allow the microphone for this website, then tap to try again.',
  'service-not-allowed': 'Allow the microphone for this website, then tap to try again.',
  'no-speech': 'Nothing heard. Tap to try again.',
  'audio-capture': 'No microphone found.',
  network: 'No connection to the speech service. Tap to try again.',
};
const $ = (id) => document.getElementById(id);
const Recognition = window.SpeechRecognition || window.webkitSpeechRecognition;
const page = decodeURIComponent(location.hash.slice(1));

function load() { try { return localStorage.getItem('language'); } catch { return null; } }
function save(value) { try { localStorage.setItem('language', value); } catch { /* private window */ } }
function send(message) { window.opener.postMessage(message, page); window.close(); }

let listening = null;

function listen() {
  listening?.abort();
  const r = listening = new Recognition();
  const mine = () => listening === r;
  let words = '';
  let problem = 'no-speech';
  r.lang = $('language').value;
  r.interimResults = true;
  r.onstart = () => { if (mine()) { $('state').textContent = 'Listening'; $('start').classList.add('on'); } };
  r.onresult = (e) => {
    if (!mine()) return;
    words = Array.from(e.results, (result) => result[0].transcript).join(' ').replace(/\s+/g, ' ').trim();
    $('words').textContent = words;
  };
  r.onerror = (e) => { problem = e.error; };
  r.onend = () => {
    if (!mine()) return;
    listening = null;
    $('start').classList.remove('on');
    if (words) send({ pastetv: 'words', text: words });
    else $('state').textContent = PROBLEMS[problem] || 'That did not work. Tap to try again.';
  };
  $('words').textContent = '';
  try { r.start(); } catch { listening = null; $('state').textContent = 'Tap to speak'; }
}

if (!window.opener || !isHomeAddress(page)) {
  $('state').textContent = 'Open this from the remote on your phone.';
  for (const id of ['start', 'language', 'cancel']) $(id).hidden = true;
} else if (!Recognition) {
  send({ pastetv: 'no-mic' });
} else {
  const own = navigator.language;
  const names = new Intl.DisplayNames([own], { type: 'language' });
  $('language').replaceChildren(...[...new Set([own, ...LANGUAGES])].map((code) => new Option(names.of(code), code)));
  $('language').value = load() || own;
  if (!$('language').value) $('language').value = own;
  $('language').addEventListener('change', () => { save($('language').value); listen(); });
  // A second tap finishes early.
  $('start').addEventListener('click', () => (listening ? listening.stop() : listen()));
  $('cancel').addEventListener('click', () => { listening?.abort(); window.close(); });
  listen();
}
