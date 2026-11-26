# -*- coding: utf-8 -*-
import io

p = 'src/main/java/cn/zjnu/a02/ai/rag/HybridRanker.java'
s = io.open(p, encoding='utf-8-sig').read()
lines = s.split('\n')
fixed = 0
for i, line in enumerate(lines):
    if 'STOP_CHARS.contains(ch)' in line and 'isBlank' in line:
        lines[i] = ('            if (ch.isBlank() || STOP_CHARS.contains(ch)'
                    ' || "，。！？、；：（）()?.,!".contains(ch)) {')
        fixed += 1
assert fixed == 1, 'expected 1 line, fixed=%d' % fixed
io.open(p, 'w', encoding='utf-8', newline='\n').write('\n'.join(lines))
print('fixed punctuation line')
