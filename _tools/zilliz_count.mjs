const B = process.env.MILVUS_URI;
const T = process.env.MILVUS_TOKEN;
const COLL = 'a02_kb_chunk_d1024';

async function call(p, b) {
  const r = await fetch(B + '/v2/vectordb/' + p, {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + T, 'Content-Type': 'application/json' },
    body: JSON.stringify(b)
  });
  return await r.json();
}

const count = await call('entities/query', {
  collectionName: COLL, filter: 'chunk_id >= 0', outputFields: ['count(*)']
});
console.log('count:', JSON.stringify(count));

const rows = await call('entities/query', {
  collectionName: COLL, filter: 'doc_code like "EX_SKILL_ESCO%"',
  outputFields: ['doc_code', 'chunk_no'], limit: 50
});
console.log('esco rows:', JSON.stringify(rows).slice(0, 500));

const all = await call('entities/query', {
  collectionName: COLL, filter: 'chunk_id >= 0',
  outputFields: ['doc_code'], limit: 200
});
const byDoc = {};
for (const r of all.data || []) byDoc[r.doc_code] = (byDoc[r.doc_code] || 0) + 1;
console.log('per doc chunks:', JSON.stringify(byDoc));
