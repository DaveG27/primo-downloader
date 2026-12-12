import { cleanUrl, saveCode } from './_store.js';

// Light per-instance limit so one person can't flood the code list.
const hits = new Map();
function limited(ip) {
  const now = Date.now();
  const list = (hits.get(ip) || []).filter((t) => now - t < 10 * 60 * 1000);
  list.push(now);
  hits.set(ip, list);
  return list.length > 20;
}

export default async function handler(req, res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  res.setHeader('Access-Control-Allow-Headers', 'Content-Type');
  if (req.method === 'OPTIONS') return res.status(204).end();
  if (req.method !== 'POST') return res.status(405).json({ error: 'Use POST' });

  const ip = String(req.headers['x-forwarded-for'] || '').split(',')[0].trim() || 'x';
  if (limited(ip)) return res.status(429).json({ error: 'Too many codes made — wait a few minutes' });

  let body = req.body;
  if (typeof body === 'string') { try { body = JSON.parse(body); } catch { body = {}; } }
  body = body || {};

  if (body.website) return res.status(400).json({ error: 'Bad request' }); // bot trap field
  const url = cleanUrl(body.url);
  if (!url) return res.status(400).json({ error: 'That isn’t a full web link. Copy the whole address, starting with https://' });
  const name = String(body.name || '').replace(/[\u0000-\u001f]/g, '').trim().slice(0, 60);

  try {
    const code = await saveCode({ url, name, created: new Date().toISOString() });
    return res.status(200).json({ code, url, name });
  } catch (e) {
    return res.status(500).json({ error: 'Couldn’t make a code right now — try again' });
  }
}
