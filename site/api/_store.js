import { put, head } from '@vercel/blob';

export const CODE_RE = /^\d{4,8}$/;

export function cleanUrl(raw) {
  let s = String(raw || '').trim();
  if (!s) return null;
  if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(s)) s = 'https://' + s;
  let u;
  try { u = new URL(s); } catch { return null; }
  if (u.protocol !== 'http:' && u.protocol !== 'https:') return null;
  if (!u.hostname.includes('.') && u.hostname !== 'localhost') return null;
  const out = u.toString();
  return out.length > 2000 ? null : out;
}

export async function readCode(code) {
  if (!CODE_RE.test(code)) return null;
  try {
    const meta = await head(`codes/${code}.json`);
    const r = await fetch(meta.url, { cache: 'no-store' });
    if (!r.ok) return null;
    return await r.json();
  } catch {
    return null;
  }
}

function randomCode(len) {
  let s = String(1 + Math.floor(Math.random() * 9));
  while (s.length < len) s += Math.floor(Math.random() * 10);
  return s;
}

export async function saveCode(entry) {
  // Short codes first (like Downloader), longer once short ones get crowded.
  for (const len of [5, 5, 5, 6, 6, 6, 7, 7, 8]) {
    const code = randomCode(len);
    try {
      await put(`codes/${code}.json`, JSON.stringify({ code, ...entry }), {
        access: 'public',
        addRandomSuffix: false,
        allowOverwrite: false,
        contentType: 'application/json',
        cacheControlMaxAge: 31536000,
      });
      return code;
    } catch (e) {
      // Already taken: try another number.
      if (!/exist/i.test(String(e && e.message))) throw e;
    }
  }
  throw new Error('No free code found, try again');
}
