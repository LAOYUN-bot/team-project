# -*- coding: utf-8 -*-
import io
import sys

sys.stdout.reconfigure(encoding='utf-8')
p = 'docs/03-测试文档.md'
s = io.open(p, encoding='utf-8-sig').read()

block = (
    '\n'
    '> **真实实例复跑（2026-11-26）**：把 `MILVUS_URI` 指向 Zilliz Cloud Serverless 免费实例\n'
    '> （`in03-c7f450661655065.serverless.ali-cn-hangzhou.cloud.zilliz.com.cn`，集合 `a02_kb_chunk_d1024`），\n'
    '> 启动日志为 `向量存储：MilvusVectorStore（REST v2 …，dim=1024，metric=COSINE）` +\n'
    '> `RAG 知识库摄取完成：10 份文档，32 个片段，耗时 4046ms`；`POST /api/kb/eval` 返回\n'
    '> Recall@5=100%、Recall@1=92.3%、MRR=0.951、关键词命中 100%、failures=0；\n'
    '> `POST /api/kb/ask` 对「Java 后端岗位需要掌握哪些技能？」返回 5 条引用（覆盖率 0.87），\n'
    '> 对「帮我写一首诗」「今天天气怎么样？」拒答（覆盖率 0.40 / 0.25）。\n'
    '>\n'
    '> 该次复跑暴露并修复了两个真实缺陷：① Zilliz 对单条 query 的 `data` 返回**扁平数组**\n'
    '> （mock 返回嵌套数组），Java 端按嵌套解析导致命中恒为空 → 改为两种形态都兼容；\n'
    '> ② 拒答第二判据原用二元组覆盖率，中文跨词边界碎片稀释分母，把「Java 后端岗位…」判成 0.14、\n'
    '> 却给「帮我写一首诗」0.33 → 改为**字符级覆盖率**并把阈值校准到 0.6（相关问句 0.8+、跑题 0–0.4），\n'
    '> 新增 2 条单测锁定该行为，单测总数 61 → 63。\n'
)

anchor = '| **Milvus(mock) + qwen3 1024 + 混合检索** | **100%** | **92.3%** | **0.951** | **100%** | 0% |\n'
assert anchor in s, 'table anchor missing'
if '真实实例复跑' not in s:
    s = s.replace(anchor, anchor + block, 1)

# 表格第三行名字改成 (mock→真实) 说明，避免与上文口径冲突
s = s.replace('| **Milvus(mock) + qwen3 1024 + 混合检索** |',
              '| **Milvus + qwen3 1024 + 混合检索**（mock 与真实实例结果一致） |')
# 口径说明里的「离线环境 Zilliz 无法直连」改为已打通
s = s.replace(
    '- 离线环境下 Zilliz Cloud 无法直连（HTTPS 被拦），Milvus 端到端用 `_tools/mock_milvus.py` 同协议验证，\n'
    '  真实实例接入步骤见 `docs/10-Milvus向量库接入.md` §4。',
    '- 本机 Windows schannel 无法发起 HTTPS（`SEC_E_NO_CREDENTIALS`），因此 PowerShell 直连会失败；'
    'Java/Node 自带 TLS 栈可正常访问。Zilliz Cloud 真实实例已联调通过（见上），'
    '本地无 Docker 时可用 `_tools/mock_milvus.py` 做同协议回归。')

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('done; Serverless count =', s.count('Serverless'))
