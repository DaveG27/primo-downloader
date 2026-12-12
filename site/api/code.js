import { readCode, CODE_RE } from './_store.js';

// GET /api/code?code=12345 → { code, url, name }  (used by the app)
// GET /12345 → redirects straight to the link (used in a browser)
export default async function handler(req, res) {
  res.setHeader('Access-Control-Allow-Origin', '*');
  const code = String(req.query.code || '').replace(/\D/g, '');
  const go = req.query.go === '1';

  const entry = CODE_RE.test(code) ? await readCode(code) : null;
  if (!entry || !entry.url) {
    res.setHeader('Cache-Control', 'public, s-maxage=30');
    if (go) {
      res.setHeader('Location', '/?missing=' + encodeURIComponent(code));
      return res.status(302).end();
    }
    return res.status(404).json({ error: 'No link found for code ' + code });
  }

  // Codes never change, so let Vercel's edge cache answer repeat lookups.
  res.setHeader('Cache-Control', 'public, max-age=300, s-maxage=86400');
  if (go) {
    res.setHeader('Location', entry.url);
    return res.status(302).end();
  }
  return res.status(200).json({ code: entry.code || code, url: entry.url, name: entry.name || '' });
}
