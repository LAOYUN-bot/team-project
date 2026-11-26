# -*- coding: utf-8 -*-
import io

p = 'src/main/java/cn/zjnu/a02/ai/rag/VectorStoreConfig.java'
s = io.open(p, encoding='utf-8-sig').read()

old = '            @Value("${a02.rag.milvus.timeout-ms:3000}") int timeoutMs) {\n\n        int dimension = embeddingService.dimension();'
new = ('            @Value("${a02.rag.milvus.timeout-ms:3000}") String timeoutMsRaw) {\n\n'
       '        int timeoutMs = parseTimeout(timeoutMsRaw);\n'
       '        int dimension = embeddingService.dimension();')
assert old in s, 'signature not found'
s = s.replace(old, new)

if 'parseTimeout(String raw)' not in s:
    anchor = '    @Bean\n'
    helper = ('    /** 超时配置容错：未配置、空串、非数字都回落到 3000ms'
              '（云端实例建议显式设 MILVUS_TIMEOUT_MS=30000）。 */\n'
              '    private static int parseTimeout(String raw) {\n'
              '        if (raw == null || raw.isBlank()) {\n'
              '            return 3000;\n'
              '        }\n'
              '        try {\n'
              '            int v = Integer.parseInt(raw.trim());\n'
              '            return v > 0 ? v : 3000;\n'
              '        } catch (NumberFormatException e) {\n'
              '            return 3000;\n'
              '        }\n'
              '    }\n\n')
    idx = s.find(anchor)
    assert idx > 0, 'bean anchor not found'
    s = s[:idx] + helper + s[idx:]

io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('patched ok')
