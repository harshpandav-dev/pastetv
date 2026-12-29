// Runs the website on this computer with a database in memory: npm run dev
import { createServer } from 'node:http';
import { readFile } from 'node:fs/promises';
import { extname } from 'node:path';

const TYPES = { '.html': 'text/html', '.css': 'text/css', '.js': 'text/javascript', '.png': 'image/png', '.webmanifest': 'application/manifest+json' };
const { headers } = JSON.parse(await readFile(new URL('vercel.json', import.meta.url))).headers[0];

/** Understands the few Redis commands that api/tv.js uses. Expiry is ignored. */
export function startDatabase() {
  const data = new Map();
  const run = ([command, key, value, ...options]) => {
    if (command === 'GET') return data.get(key) ?? null;
    if (command === 'INCR') { data.set(key, String(Number(data.get(key) ?? 0) + 1)); return Number(data.get(key)); }
    if (command === 'SET') {
      if (options.includes('NX') && data.has(key)) return null;
      data.set(key, String(value));
      return 'OK';
    }
    throw new Error('Unknown command ' + command);
  };
  const server = createServer(async (req, res) => {
    let body = '';
    for await (const part of req) body += part;
    res.end(JSON.stringify({ result: run(JSON.parse(body)) }));
  });
  return new Promise((resolve) => server.listen(0, '127.0.0.1', () => {
    process.env.KV_REST_API_URL = `http://127.0.0.1:${server.address().port}`;
    process.env.KV_REST_API_TOKEN = 'dev';
    resolve({ server, data });
  }));
}

export function startSite(port) {
  const server = createServer(async (req, res) => {
    const { pathname } = new URL(req.url, 'http://localhost');
    for (const h of headers) res.setHeader(h.key, h.value);
    if (pathname === '/api/tv') {
      const api = await import('./api/tv.js');
      let body = '';
      for await (const part of req) body += part;
      const request = new Request('http://localhost' + req.url, { method: req.method, headers: req.headers, body: body || undefined });
      const response = await api[req.method === 'POST' ? 'POST' : 'GET'](request);
      res.writeHead(response.status, Object.fromEntries(response.headers));
      return res.end(await response.text());
    }
    const file = pathname === '/' ? '/index.html' : pathname;
    try {
      if (!/^\/[\w-]+\.\w+$/.test(file)) throw new Error('not a page');
      const bytes = await readFile(new URL('.' + file, import.meta.url));
      res.setHeader('Content-Type', TYPES[extname(file)] || 'application/octet-stream');
      res.end(bytes);
    } catch {
      res.writeHead(404).end('Not found');
    }
  });
  return new Promise((resolve) => server.listen(port, () => resolve(server)));
}

if (process.argv[1] === new URL(import.meta.url).pathname) {
  await startDatabase();
  await startSite(3000);
  console.log('http://localhost:3000');
}
