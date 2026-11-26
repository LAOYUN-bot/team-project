# -*- coding: utf-8 -*-
import io

p = 'docs/02-需求与设计.md'
s = io.open(p, encoding='utf-8').read()
s = s.replace('### 4.2 表清单（45 张，按域分组）', '### 4.2 表清单（49 张，按域分组）')
s = s.replace('DB[("H2 / MySQL<br/>业务真相源 45 张表")]', 'DB[("H2 / MySQL<br/>业务真相源 49 张表")]')
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)

p = 'docs/05-测试与迭代记录.md'
s = io.open(p, encoding='utf-8').read()
old = '| 七轮 | 课程合规补齐 | MyBatis 分层、实验报告、个人总结、视频脚本 |'
new = old + '\n| 八轮 | RAG 升级：Milvus REST 向量库 + Ollama 语义向量 + 混合检索 | 单测 46→61；Recall@1 63.5%→92.3%、MRR 0.783→0.951（52 条评测集）；`docs/10-Milvus向量库接入.md` |'
assert old in s, 'iteration row not found'
s = s.replace(old, new)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('ok')
