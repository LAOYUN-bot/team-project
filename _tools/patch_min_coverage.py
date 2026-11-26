# -*- coding: utf-8 -*-
import io

p = 'src/main/java/cn/zjnu/a02/ai/rag/RagService.java'
s = io.open(p, encoding='utf-8-sig').read()
s = s.replace('@Value("${a02.rag.min-coverage:0.3}")', '@Value("${a02.rag.min-coverage:0.6}")')
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)

p = 'src/main/resources/application.yml'
s = io.open(p, encoding='utf-8-sig').read()
s = s.replace('    min-coverage: 0.3    # 问题实词在片段中的覆盖率阈值（第二判据，防跑题强答）',
              '    min-coverage: 0.6    # 问题实词「字符」覆盖阈值（第二判据，防跑题强答；'
              '字符级对中文不分词更稳，实测相关问句 0.8+、跑题 0–0.4）')
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('config patched')
