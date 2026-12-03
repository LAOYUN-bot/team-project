#!/usr/bin/env node
/**
 * 岗位 RAG 覆盖率检查（只读，会写检索日志）。
 *
 * 用法：node tools/rag_job_check.mjs
 * 前置：应用已启动（默认 http://127.0.0.1:8080），demo/demo1234 可用。
 *
 * 通过标准：每个岗位至少 3 份文档、至少 1 个岗位专属片段进入 query 的 Top-5。
 */
const BASE = process.env.A02_BASE || 'http://127.0.0.1:8080';

const JOBS = [
  ['1001', 'Java 后端开发工程师'],
  ['4007', '服务端开发工程师'],
  ['4009', '跨端开发工程师'],
  ['1003', '前端开发工程师'],
  ['1002', '数据分析师'],
  ['4008', '数据工程师'],
  ['1004', 'AI 应用工程师'],
  ['4010', '算法工程师'],
  ['4011', '产品经理'],
  ['4012', '产品运营'],
  ['4013', 'UI/UX 设计师'],
  ['4014', '交互设计师'],
  ['4015', '测试开发工程师'],
  ['4016', '运维开发工程师'],
  ['4017', '市场专员'],
  ['4018', '销售管培生'],
  ['4019', '人力资源专员'],
  ['4020', '财务专员'],
  ['4021', '课程设计师'],
  ['4022', '金融分析师'],
];

let cookie = '';

async function request(path, options = {}) {
  const res = await fetch(BASE + path, {
    ...options,
    headers: {
      'Content-Type': 'application/json',
      ...(cookie ? { Cookie: cookie } : {}),
      ...(options.headers || {}),
    },
  });
  const setCookies = res.headers.getSetCookie ? res.headers.getSetCookie() : [];
  if (setCookies.length) cookie = setCookies.map((v) => v.split(';')[0]).join('; ');
  const body = await res.json().catch(() => ({}));
  if (!res.ok || body.code !== 0) {
    throw new Error(`${options.method || 'GET'} ${path} -> HTTP ${res.status} ${JSON.stringify(body)}`);
  }
  return body.data;
}

async function main() {
  await request('/api/auth/login', {
    method: 'POST',
    body: JSON.stringify({ username: 'demo', password: 'demo1234' }),
  });

  const stats = await request('/api/kb/stats');
  const byJob = new Map((stats.jobCounts || []).map((j) => [String(j.jobCode), j]));
  const rows = [];
  let failed = 0;

  for (const [code, name] of JOBS) {
    const jobStat = byJob.get(code);
    const docs = jobStat ? Number(jobStat.docs) : 0;
    const chunks = jobStat ? Number(jobStat.chunks) : 0;

    const search = await request('/api/kb/search', {
      method: 'POST',
      body: JSON.stringify({ query: `${name} 岗位职责 核心技能 常用工具`, topK: 5 }),
    });
    const hits = search.hits || [];
    const own = hits.find((h) => String(h.docCode || '').startsWith(`EX_JD_${code}_`));
    const ok = docs >= 3 && !!own;
    if (!ok) failed++;
    rows.push({
      岗位: `${code} ${name}`,
      文档数: docs,
      片段数: chunks,
      Top5岗位专属命中: own ? own.docCode : '—',
      最高分: hits[0] ? hits[0].score : 0,
      结果: ok ? 'OK' : 'FAIL',
    });
  }

  console.table(rows);
  const totalDocs = (stats.docs || []).filter((d) => d.jobCode).length;
  console.log(`岗位文档 ${totalDocs} 份；失败 ${failed}/${JOBS.length}`);
  if (failed > 0) process.exitCode = 1;
}

main().catch((e) => {
  console.error(e);
  process.exitCode = 1;
});
