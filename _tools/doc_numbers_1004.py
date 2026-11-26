# -*- coding: utf-8 -*-
import io
import sys

sys.stdout.reconfigure(encoding='utf-8')

edits = {
    'README.md': [
        ('# 4) 单元测试：61 项（雷达公式 / 结构化输出契约 / 安全与隐私 / Milvus 客户端 / 混合排序 / Ollama 向量）',
         '# 4) 单元测试：63 项（雷达公式 / 结构化输出契约 / 安全与隐私 / Milvus 客户端 / 混合排序 / 覆盖率判据 / Ollama 向量）'),
        ('实测结果：**61 + 60 + 862 + 6 + 13 = 1002 项检查全部通过**，RAG Recall@5 = 100%、Recall@1 = 92.3%。',
         '实测结果：**63 + 60 + 862 + 6 + 13 = 1004 项检查全部通过**，RAG Recall@5 = 100%、'
         'Recall@1 = 92.3%、MRR = 0.951（Zilliz Cloud 真实实例复跑一致）。'),
        ('`docs/03-测试文档.md`（1002 项检查 + RAG 评测）', '`docs/03-测试文档.md`（1004 项检查 + RAG 评测）'),
        ('├─ src/test/java/               ← 61 个单元测试 + 离线执行器 SelfTestRunner',
         '├─ src/test/java/               ← 63 个单元测试 + 离线执行器 SelfTestRunner'),
    ],
    'docs/01-项目概要.md': [
        ('| 测试 | JUnit 5 + 自研零依赖自检脚本 | 6.0.3 | ★ | 1002 项检查 |',
         '| 测试 | JUnit 5 + 自研零依赖自检脚本 | 6.0.3 | ★ | 1004 项检查 |'),
        ('✅ 测试文档（1002 项检查）；视频脚本已备，**待录制**',
         '✅ 测试文档（1004 项检查）；视频脚本已备，**待录制**'),
        ('| 测试 | ✅ 1002 项检查全部通过（61 单测 + 60 接口 + 862 图表断言 + 6 静态 + 13 MCP） |',
         '| 测试 | ✅ 1004 项检查全部通过（63 单测 + 60 接口 + 862 图表断言 + 6 静态 + 13 MCP） |'),
    ],
    'docs/05-测试与迭代记录.md': [
        ('| 六轮 | 测试体系建设 | **1002 项检查**，修复 4 个缺陷 |',
         '| 六轮 | 测试体系建设 | **1004 项检查**，修复 4 个缺陷 |'),
    ],
    'docs/AI使用公约.md': [
        ('| **第二关：有断言** | 自动化测试 | 1002 项检查（61 单测 + 60 接口 + 862 图表断言 + 6 静态 + 13 MCP） |',
         '| **第二关：有断言** | 自动化测试 | 1004 项检查（63 单测 + 60 接口 + 862 图表断言 + 6 静态 + 13 MCP） |'),
    ],
}

for path, pairs in edits.items():
    s = io.open(path, encoding='utf-8-sig').read()
    for a, b in pairs:
        assert a in s, path + ' missing: ' + a[:40]
        s = s.replace(a, b)
    io.open(path, 'w', encoding='utf-8', newline='\n').write(s)
    print('updated', path)
