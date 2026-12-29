import { after, before, beforeEach, test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { startDatabase } from './dev.mjs';
import { GET, POST } from './api/tv.js';
import { isHomeAddress } from './home.js';
import { clean, idFor, scanned } from './app.js';

let db;
before(async () => { db = await startDatabase(); });
beforeEach(() => db.data.clear());
after(() => db.server.close());

const ID = 'a'.repeat(64);
const OWNER = 'b'.repeat(64);
const HOME = 'http://192.168.1.20:8765';
const get = (id) => GET(new Request('http://localhost/api/tv?id=' + id));
const post = (body) => POST(new Request('http://localhost/api/tv', { method: 'POST', body: typeof body === 'string' ? body : JSON.stringify(body) }));

test('id matches the TV app', async () => {
  // The same value is checked in LogicTest.kt.
  assert.equal(await idFor('K7MP4XQ9'), 'b4b10c8ed060d242704e3ca609f4493a0f59634538701d1d5b6ef3ba19b8dd1b');
});

test('codes and QR links are read', () => {
  assert.equal(clean(' k7mp-4xq9 '), 'K7MP4XQ9');
  assert.deepEqual(scanned('#K7MP4XQ9/Living%20Room'), { code: 'K7MP4XQ9', name: 'Living Room' });
  assert.deepEqual(scanned('#K7MP4XQ9/%E0%A4'), { code: 'K7MP4XQ9', name: '' });
  for (const bad of ['', '#', '#123', '#K7MP4XQ0', '#K7MP4XQ9Z']) assert.equal(scanned(bad), null);
});

test('a TV is saved, found and moved to a new address', async () => {
  assert.equal((await get(ID)).status, 404);
  assert.equal((await post({ id: ID, owner: OWNER, address: HOME })).status, 200);
  assert.deepEqual(await (await get(ID)).json(), { address: HOME });
  const next = 'http://10.0.0.7:8766';
  assert.equal((await post({ id: ID, owner: OWNER, address: next })).status, 200);
  assert.deepEqual(await (await get(ID)).json(), { address: next });
});

test('nobody else can change the address, and secrets are not stored', async () => {
  await post({ id: ID, owner: OWNER, address: HOME });
  assert.equal((await post({ id: ID, owner: 'c'.repeat(64), address: 'http://192.168.1.66:8765' })).status, 403);
  assert.deepEqual(await (await get(ID)).json(), { address: HOME });
  assert.ok(![...db.data.values()].join().includes(OWNER));
});

test('only home addresses are accepted', async () => {
  for (const good of [HOME, 'http://172.16.0.1:8775', 'http://10.1.2.3:8765']) assert.ok(isHomeAddress(good), good);
  for (const bad of ['http://8.8.8.8:8765', 'https://192.168.1.2:8765', 'http://192.168.1.2:80', 'http://172.32.0.1:8765',
    'http://192.168.1.2:8765/x', 'http://192.168.1.2:8765@evil.example', 'http://192.168.1.999:8765', 'javascript:alert(1)']) {
    assert.ok(!isHomeAddress(bad), bad);
    assert.equal((await post({ id: ID, owner: OWNER, address: bad })).status, 400, bad);
  }
});

test('bad requests are refused', async () => {
  assert.equal((await get('short')).status, 400);
  for (const body of ['{oops', 'null', '{}', { id: [ID], owner: OWNER, address: HOME }]) assert.equal((await post(body)).status, 400);
});

test('too many requests are stopped', async () => {
  let last;
  for (let i = 0; i < 31; i++) last = await get(ID);
  assert.equal(last.status, 429);
});

test('the website and the TV page share one stylesheet', () => {
  const css = (path) => readFileSync(new URL(path, import.meta.url), 'utf8');
  assert.equal(css('app.css'), css('../app/src/main/assets/web/app.css'));
});
