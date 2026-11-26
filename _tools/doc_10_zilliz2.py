# -*- coding: utf-8 -*-
import io
import sys

sys.stdout.reconfigure(encoding='utf-8')
p = 'docs/10-Milvus向量库接入.md'
s = io.open(p, encoding='utf-8-sig').read()

anchor = '> 本机现状（2026-11-26 核查）：HTTPS 出网被校园网/防火墙拦截'
i = s.find(anchor)
assert i > 0, 'https note not found'
j = s.find('有可访问网络的环境按上面三条环境变量即可切换，无需改代码。', i)
assert j > i, 'note end not found'
j = j + len('有可访问网络的环境按上面三条环境变量即可切换，无需改代码。')

new_note = (
    '> **本机实测（2026-11-26）**：Zilliz Cloud Serverless 免费实例已联调通过 —— \n'
    '> 集合 `a02_kb_chunk_d1024`（dim=1024、COSINE、AUTOINDEX）由客户端自动创建并 load，\n'
    '> 摄取 10 份文档 / 32 个片段耗时 4046ms，`POST /api/kb/eval` 复跑 Recall@5=100%、\n'
    '> Recall@1=92.3%、MRR=0.951、failures=0。两个与托管实例相关的坑已写进代码：\n'
    '>\n'
    '> 1. **冷启动慢 + 超时**：首次 `collections/create` 可能 >30s，默认 3000ms 超时会直接回退 JDBC，\n'
    '>    请显式设 `MILVUS_TIMEOUT_MS=60000`（客户端对空串/非数字也会回落到 3000，不会启动失败）。\n'
    '> 2. **search 响应是扁平数组**：单条 query 时 Zilliz 返回 `data:[{...},{...}]`，而本地 mock 返回\n'
    '>    `data:[[{...}]]`；客户端现在两种形态都兼容（`MilvusVectorStore.search`），否则会出现\n'
    '>    「摄取成功、统计正常、检索恒为空」的假象。\n'
    '>\n'
    '> 另注：本机 PowerShell 的 HTTPS 不可用（`SEC_E_NO_CREDENTIALS`，schannel 栈问题），\n'
    '> 用 `Invoke-WebRequest` 测 Zilliz 会误判成「网络被拦」；Java / Node 自带 TLS 栈可正常访问。'
)
s = s[:i] + new_note + s[j:]

s = s.replace('| **Milvus(mock) + qwen3 1024 + 混合检索** | **100%** | **92.3%** | **0.951** | **100%** | 0% |',
              '| **Milvus + qwen3 1024 + 混合检索**（mock 与真实 Zilliz 一致） | **100%** | **92.3%** | **0.951** | **100%** | 0% |')

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('docs/10 updated; len', len(s))
