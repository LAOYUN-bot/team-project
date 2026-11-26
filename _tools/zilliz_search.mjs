const BASE = process.env.MILVUS_URI;
const TOKEN = process.env.MILVUS_TOKEN;
const COLL = 'a02_kb_chunk_d1024';

async function post(path, body) {
  const t = Date.now();
  const r = await fetch(BASE + '/v2/vectordb/' + path, {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + TOKEN, 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  });
  const text = await r.text();
  console.log('==', path, r.status, Date.now() - t, 'ms');
  console.log(text.slice(0, 700));
  return text;
}

(async () => {
  await post('collections/describe', { collectionName: COLL });
  await post('entities/query', {
    collectionName: COLL,
    filter: 'chunk_id >= 0',
    outputFields: ['chunk_id', 'doc_code', 'chunk_no'],
    limit: 5
  });
  const emb = await fetch('http://127.0.0.1:11434/api/embed', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ model: 'qwen3-embedding:0.6b', input: ['Java 后端岗位需要掌握哪些技能？'] })
  }).then(r => r.json());
  const vec = emb.embeddings[0];
  console.log('vec dim', vec.length);
  await post('entities/search', {
    collectionName: COLL,
    data: [vec],
    annsField: 'vector',
    limit: 5,
    outputFields: ['chunk_id', 'doc_code', 'content']
  });
})();
