const BASE = process.env.MILVUS_URI;
const TOKEN = process.env.MILVUS_TOKEN;
const COLL = process.env.MILVUS_COLLECTION || 'a02_kb_chunk_d1024';

async function post(path, body) {
  const t = Date.now();
  const r = await fetch(BASE + '/v2/vectordb/' + path, {
    method: 'POST',
    headers: { Authorization: 'Bearer ' + TOKEN, 'Content-Type': 'application/json' },
    body: JSON.stringify(body)
  });
  const text = await r.text();
  console.log(path, 'HTTP', r.status, 'ms', Date.now() - t, text.slice(0, 300));
  return { status: r.status, text };
}

const dim = Number(process.env.MILVUS_DIM || 1024);

(async () => {
  await post('collections/has', { collectionName: COLL });
  const fields = [
    { fieldName: 'id', dataType: 'VarChar', isPrimary: true, elementTypeParams: { max_length: 64 } },
    { fieldName: 'chunk_id', dataType: 'Int64' },
    { fieldName: 'doc_id', dataType: 'Int64' },
    { fieldName: 'doc_code', dataType: 'VarChar', elementTypeParams: { max_length: 64 } },
    { fieldName: 'doc_title', dataType: 'VarChar', elementTypeParams: { max_length: 512 } },
    { fieldName: 'chunk_no', dataType: 'Int32' },
    { fieldName: 'content', dataType: 'VarChar', elementTypeParams: { max_length: 8192 } },
    { fieldName: 'source', dataType: 'VarChar', elementTypeParams: { max_length: 256 } },
    { fieldName: 'category', dataType: 'VarChar', elementTypeParams: { max_length: 64 } },
    { fieldName: 'vector', dataType: 'FloatVector', elementTypeParams: { dim } }
  ];
  await post('collections/create', {
    collectionName: COLL,
    schema: { autoId: false, enableDynamicField: false, fields },
    indexParams: [{ fieldName: 'vector', indexName: 'vector_idx', metricType: 'COSINE', indexType: 'AUTOINDEX' }]
  });
  await post('collections/load', { collectionName: COLL });
})();
