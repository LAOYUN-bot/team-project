import fs from 'node:fs';

const OUT = 'C:/Users/Lenovo/Desktop/团队项目实训/team-project/src/main/resources/kb/external';
const UA = { 'User-Agent': 'Mozilla/5.0 (compatible; course-project/1.0)' };

const esc = (v) => {
  if (typeof v === 'string') return v.replace(/\s+/g, ' ').trim();
  if (v && typeof v === 'object' && typeof v.literal === 'string') return v.literal.replace(/\s+/g, ' ').trim();
  return '';
};

async function getJson(url) {
  const r = await fetch(url, { headers: UA });
  return await r.json();
}

const jobs = [
  { query: 'software developer', file: 'EX_SKILL_ESCO_SOFTWARE_DEVELOPER.md', cn: '软件开发工程师' },
  { query: 'data analyst', file: 'EX_SKILL_ESCO_DATA_ANALYST.md', cn: '数据分析师' }
];

for (const job of jobs) {
  const s = await getJson('https://ec.europa.eu/esco/api/search?text=' + encodeURIComponent(job.query) +
    '&language=en&type=occupation&limit=5');
  const results = (s._embedded && s._embedded.results) || [];
  const pick = results.find((x) => new RegExp(job.query.split(' ')[0], 'i').test(x.title)) || results[0];
  if (!pick) throw new Error('no ESCO result for ' + job.query);
  const d = await getJson('https://ec.europa.eu/esco/api/resource/occupation?uri=' +
    encodeURIComponent(pick.uri) + '&language=en');

  const desc = esc(d.description && d.description.en);
  const alt = ((d.alternativeLabel && d.alternativeLabel.en) || []).slice(0, 6).join('、');
  const skills = ((d._links && d._links.hasEssentialSkill) || []).slice(0, 14);

  const L = [];
  L.push('# ' + job.cn + '（ESCO 职业分类摘编：' + esc(pick.title) + '）');
  L.push('');
  L.push('> 来源：ESCO（European Skills, Competences, Occupations）公开 API，许可 CC BY 4.0。');
  L.push('> 抓取日期：2026-11-26；职业 URI：' + pick.uri);
  L.push('> 用途：作为「岗位—技能」的稳定外部基线，校准项目内置画像，不替代企业 JD。');
  L.push('');
  L.push('## 一、职业定义（ESCO 英文原文摘编）');
  L.push('');
  L.push(desc || '（ESCO 未提供英文描述）');
  L.push('');
  if (alt) {
    L.push('同义名称：' + alt);
    L.push('');
  }
  L.push('## 二、必备技能（essential skills，共 ' + skills.length + ' 项）');
  L.push('');
  for (const k of skills) L.push('- ' + esc(k.title));
  L.push('');
  L.push('## 三、与项目内置画像的对应关系');
  L.push('');
  L.push('岗位画像不是拍脑袋写的，本项目用了三层语料：');
  L.push('');
  L.push('1. **稳定基线**：ESCO / O*NET 的职业定义与技能清单（本条、`EX_SKILL_FRAMEWORK`、`EX_OCCUPATION_SOFTWARE_DEVELOPER`）；');
  L.push('2. **市场信号**：企业招聘 JD 要点摘编（`EX_JD_*`）；');
  L.push('3. **政策约束**：生成式 AI 服务合规要求（`EX_POLICY_GENAI`）。');
  L.push('');
  L.push('检索命中时会带回 `doc_code` 与原文链接，所以「这个技能要求从哪来」是可以回溯的 —— 这是课程要求里「AI 结论要能验证」的最小实现。');
  L.push('');
  fs.writeFileSync(OUT + '/' + job.file, L.join('\n'), 'utf8');
  console.log('wrote', job.file, 'skills=' + skills.length, 'desc=' + desc.length);
}
