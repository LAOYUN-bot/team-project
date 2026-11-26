const u = "https://in03-c7f450661655065.serverless.ali-cn-hangzhou.cloud.zilliz.com.cn/v2/vectordb/collections/list";
fetch(u, { method: "POST", headers: { "Authorization": "Bearer db_c7f450661655065:Du0?Yh{B1^vh)ZB?", "Content-Type": "application/json" }, body: JSON.stringify({ dbName: "default" }) })
  .then(async r => { const t = await r.text(); console.log("HTTP", r.status); console.log(t.slice(0, 600)); })
  .catch(e => { console.log("ERR", e.message, e.cause && e.cause.code); });
