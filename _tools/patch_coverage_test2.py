# -*- coding: utf-8 -*-
import io

p = 'src/test/java/cn/zjnu/a02/ai/rag/HybridRankerTest.java'
s = io.open(p, encoding='utf-8-sig').read()

old = '''        String corpus = "# Java 后端开发工程师岗位能力要求\\n后端岗位对工程能力的要求包括分层设计、"
                + "单元测试与接口文档；熟悉 Spring Boot 与 MySQL。";'''
new = '''        String corpus = "# Java 后端开发工程师岗位能力要求\\n后端岗位需要掌握 Java 基础、"
                + "Spring Boot 与 MySQL；需要具备分层设计、单元测试与接口文档等工程技能。";'''
assert old in s, 'corpus not found'
s = s.replace(old, new)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
print('test corpus updated')
