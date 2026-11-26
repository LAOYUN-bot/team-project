const BASE = 'http://127.0.0.1:8080';
const STOP = new Set('的了着过吗呢吧啊是在有和与对把被就都也这那我你他她它个们么怎'.split(''));
const GENERIC = new Set(['哪些', '什么', '怎么', '如何', '是否', '可以', '需要', '我们', '这个', '那个', '一下', '请问', '帮我']);

const qs = [
  'Java 后端岗位需要掌握哪些技能？',
  'AI 安全要防哪些风险？',
  '今天天气怎么样？',
  '帮我写一首诗',
  'RAG 的效果怎么评估？',
  '中级后端岗位通常还要求什么？',
  '你是谁？',
  '我要转行做数据分析，需要学什么？'
];

function bigrams(text) {
  const out = [];
  const clean = text.replace(/[\s，。！？、；：""''（）()?.,!]/g, '');
  for (let i = 0; i + 1 < clean.length; i++) {
    const bg = clean.slice(i, i + 2);
    if (STOP.has(bg[0]) || STOP.has(bg[1])) continue;
    if (GENERIC.has(bg)) continue;
    out.push(bg);
  }
  return [...new Set(out)];
}
function chars(text) {
  const clean = text.replace(/[\s，。！？、；：""''（）()?.,!]/g, '');
  return [...new Set([...clean].filter((c) => !STOP.has(c)))];
}

(async () => {
  const login = await fetch(BASE + '/api/auth/login', {
    method: 'POST', headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ username: 'demo', password: 'demo1234' })
  }).then((r) => r.json());
  const token = login.data.token;
  for (const q of qs) {
    const r = await fetch(BASE + '/api/kb/search', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + token },
      body: JSON.stringify({ query: q, topK: 3 })
    }).then((x) => x.json());
    const hits = r.data.hits || [];
    const corpus = hits.map((h) => h.content).join('\n');
    const bg = bigrams(q);
    const bgHit = bg.filter((t) => corpus.includes(t)).length;
    const ch = chars(q);
    const chHit = ch.filter((c) => corpus.includes(c)).length;
    console.log(JSON.stringify({
      q,
      top: hits.length ? Number(hits[0].score) : 0,
      bg: bg.length + '/' + bgHit + '=' + (bg.length ? (bgHit / bg.length).toFixed(2) : '0'),
      ch: ch.length + '/' + chHit + '=' + (ch.length ? (chHit / ch.length).toFixed(2) : '0')
    }));
  }
})();
