const urls = [
  'https://www.onetonline.org/link/summary/15-2051.00',
  'https://ec.europa.eu/esco/api/search?text=java%20developer&language=en&type=occupation',
  'https://ec.europa.eu/esco/api/resource/occupation?uri=http%3A%2F%2Fdata.europa.eu%2Fesco%2Foccupation%2F0006b5f0-2f4e-4b1e-9c1f-1a2b3c4d5e6f&language=en'
];

for (const u of urls) {
  try {
    const t = Date.now();
    const r = await fetch(u, { headers: { 'User-Agent': 'Mozilla/5.0 (compatible; course-project/1.0)' } });
    const txt = await r.text();
    console.log('==', r.status, Date.now() - t, 'ms', txt.length, 'bytes', u);
    const stripped = txt.replace(/<script[\s\S]*?<\/script>/gi, ' ').replace(/<style[\s\S]*?<\/style>/gi, ' ')
      .replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
    console.log('text head:', stripped.slice(0, 220));
  } catch (e) {
    console.log('ERR', u, e.message);
  }
}
