# -*- coding: utf-8 -*-
import io

p = 'src/main/java/cn/zjnu/a02/ai/rag/MilvusVectorStore.java'
s = io.open(p, encoding='utf-8-sig').read()

old = '''        Object first = outer.get(0);
        if (!(first instanceof List<?> rows)) {
            return List.of();
        }
'''
new = '''        // Milvus/Zilliz 单条 query 的 data 可能是「扁平行列表」，也可能是按 query 分组的嵌套列表。
        // 两种都兼容：首元素是列表则取该组，否则直接把 data 当作行列表。
        Object first = outer.get(0);
        List<?> rows = (first instanceof List<?> nested) ? nested : outer;
        if (rows.isEmpty()) {
            return List.of();
        }
'''
assert old in s, 'parse block not found'
s = s.replace(old, new)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('patched ok')
