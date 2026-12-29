// Remembers which home address a TV has now. Stores: id -> { address, owner }.
// The id is a one-way value made from the TV's code, and owner is a hash, so neither code nor pasted text is here.
import { createHash } from 'node:crypto';

const HEX = /^[0-9a-f]{64}$/;
const KEEP_SECONDS = 60 * 24 * 60 * 60;
const PER_MINUTE = 30;

async function redis(...command) {
  const url = process.env.KV_REST_API_URL || process.env.UPSTASH_REDIS_REST_URL;
  const token = process.env.KV_REST_API_TOKEN || process.env.UPSTASH_REDIS_REST_TOKEN;
  if (!url || !token) throw new Error('Database is not set up');
  const response = await fetch(url, {
    method: 'POST', headers: { Authorization: `Bearer ${token}` }, body: JSON.stringify(command),
  });
  const data = await response.json();
  if (!response.ok || data.error) throw new Error('Database error');
  return data.result;
}

/** Only addresses inside a home network, so the website can never be used to send people elsewhere. */
export function isHomeAddress(address) {
  const m = /^http:\/\/(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3}):(\d{4})$/.exec(address);
  if (!m) return false;
  const [a, b, c, d, port] = m.slice(1).map(Number);
  if (Math.max(a, b, c, d) > 255 || port < 8765 || port > 8775) return false;
  return a === 10 || (a === 192 && b === 168) || (a === 172 && b >= 16 && b <= 31);
}

const reply = (status, body) => Response.json(body, { status, headers: { 'Cache-Control': 'no-store' } });

async function limited(request) {
  const ip = (request.headers.get('x-forwarded-for') || '').split(',')[0].trim();
  const key = 'rate:' + createHash('sha256').update(ip).digest('hex').slice(0, 24);
  // SET first, so the counter always expires.
  await redis('SET', key, 0, 'EX', 60, 'NX');
  return await redis('INCR', key) > PER_MINUTE;
}

async function guard(request, work) {
  try {
    if (await limited(request)) return reply(429, { error: 'too_many' });
    return await work();
  } catch (error) {
    console.error(error.message);
    return reply(503, { error: 'unavailable' });
  }
}

export function GET(request) {
  return guard(request, async () => {
    const id = new URL(request.url, 'http://localhost').searchParams.get('id') || '';
    if (!HEX.test(id)) return reply(400, { error: 'bad_request' });
    const saved = await redis('GET', 'tv:' + id);
    return saved ? reply(200, { address: JSON.parse(saved).address }) : reply(404, { error: 'not_found' });
  });
}

export function POST(request) {
  return guard(request, async () => {
    const { id, owner, address } = await request.json().catch(() => ({})) || {};
    if (![id, owner, address].every((v) => typeof v === 'string') || !HEX.test(id) || !HEX.test(owner) || !isHomeAddress(address)) {
      return reply(400, { error: 'bad_request' });
    }
    const ownerHash = createHash('sha256').update(owner).digest('hex');
    const saved = await redis('GET', 'tv:' + id);
    // Only the TV that made the entry may change it, not everyone who knows the code.
    if (saved && JSON.parse(saved).owner !== ownerHash) return reply(403, { error: 'forbidden' });
    await redis('SET', 'tv:' + id, JSON.stringify({ address, owner: ownerHash }), 'EX', KEEP_SECONDS);
    return reply(200, {});
  });
}
