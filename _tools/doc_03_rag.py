# -*- coding: utf-8 -*-
import io

p = 'docs/03-测试文档.md'
s = io.open(p, encoding='utf-8-sig').read()

# 1) 补两条覆盖率单测到 HybridRankerTest 清单
anchor = '  ✓ 确定性：余弦相同的时候按 chunkId 升序，重复调用结果一致\n'
add = ('  ✓ 覆盖率：相关问句字符覆盖 ≥0.7、跑题问句 ≤0.4（中文不分词也能区分）\n'
       '  ✓ 覆盖率边界：疑问虚词与标点不参与分母，「岗位？」对正文「后端岗位能力」= 1.0\n')
assert anchor in s
s = s.replace(anchor, anchor + add, 1)

# 2) 跑题用例说明改成字符覆盖率口径
old = '| 跑题问题 | 「2027 年浙江省高考录取分数线是多少？」 | **拒答** | ✅ 拒答（相关度 0.2335 但**实词覆盖率 0**，触发第二判据） |'
new = ('| 跑题问题 | 「2027 年浙江省高考录取分数线是多少？」 | **拒答** | ✅ 拒答（相关度 0.2335，'
       '**字符覆盖率 0** 触发第二判据） |\n'
       '| 跑题问题（贴近语料） | 「帮我写一首诗」 | **拒答** | ✅ 拒答（topScore 0.180、覆盖率 0.40） |\n'
       '| 同义改写 | 「我要转行做数据分析，需要学什么？」 | 带来源回答 | ✅ 引用 5 条，覆盖率 0.82 |')
assert old in s
s = s.replace(old, new)

# 3) 在评估输出后补一段「真实实例复跑」，若已存在则跳过
marker = '真实 Zilliz Cloud 实例复跑'
if marker not in s:
    pos = s.find('  Recall@1      = 92.3%')
    assert pos > 0
    end = s.find('```', pos)
    insert = ('```\n\n'
              '> **真实实例复跑（2026-11-26）**：把 `MILVUS_URI` 指向 Zilliz Cloud Serverless 免费实例'
              '（`in03-c7f450661655065.serverless.ali-cn-hangzhou.cloud.zilliz.com.cn`，集合 '
              '`a02_kb_chunk_d1024`），启动日志为 `向量存储：MilvusVectorStore（REST v2 …，dim=1024，'
              'metric=COSINE）` + `RAG 知识库摄取完成：10 份文档，32 个片段，耗时 4046ms`；'
              '`POST /api/kb/eval` 返回 Recall@5=100%、Recall@1=92.3%、MRR=0.951、关键词命中 100%、'
              'failures=0（与本地 mock 一致，说明协议实现与真实服务兼容）。\n'
              '> 该次复跑暴露并修复了两个真实缺陷：① Zilliz 对单条 query 的 `data` 返回**扁平数组**'
              '（mock 返回嵌套数组），Java 端按嵌套解析导致命中恒为空 → 改为两种形态都兼容；'
              '② 拒答第二判据原用二元组覆盖率，中文跨词边界碎片稀释分母，把「Java 后端岗位…」判成 0.14、'
              '却给「帮我写一首诗」0.33 → 改为**字符级覆盖率**并把阈值校准到 0.6（相关 0.8+、跑题 0–0.4）。\n')
    s = s[:end] + insert + s[end:]
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('03 rag section updated')
