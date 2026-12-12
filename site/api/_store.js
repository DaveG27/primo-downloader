import { put, head } from '@vercel/blob';

export const CODE_RE = /^\d{4,8}$/;

// File types people paste by mistake instead of a full link (e.g. "app-latest.apk").
const FILE_EXT = /^(apk|apks|xapk|obb|zip|rar|7z|exe|msi|bin|img|iso|mp4|mkv|avi|mov|mp3|m3u|m3u8|jpg|jpeg|png|gif|webp|pdf|txt|json|xml|html?)$/i;

export function okHost(h) {
  if (/^\d{1,3}(\.\d{1,3}){3}$/.test(h)) return true; // IP address
  const parts = h.split('.');
  if (parts.length < 2 || parts.some((p) => !p)) return false;
  const tld = parts[parts.length - 1];
  if (!/^([a-z]{2,24}|xn--[a-z0-9-]+)$/i.test(tld)) return false;
  return !FILE_EXT.test(tld);
}

export function cleanUrl(raw) {
  let s = String(raw || '').trim();
  if (!s) return null;
  if (!/^[a-z][a-z0-9+.-]*:\/\//i.test(s)) s = 'https://' + s;
  let u;
  try { u = new URL(s); } catch { return null; }
  if (u.protocol !== 'http:' && u.protocol !== 'https:') return null;
  if (!okHost(u.hostname)) return null;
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
