# -*- coding: utf-8 -*-
import io

p = 'src/test/java/cn/zjnu/a02/ai/rag/HybridRankerTest.java'
s = io.open(p, encoding='utf-8-sig').read()

end = s.rstrip()
assert end.endswith('}'), 'unexpected tail'
body = end[:-1].rstrip() + '\n\n'

add = '''    @Test
    void charCoverageSeparatesOnTopicFromOffTopic() {
        String corpus = "# Java 后端开发工程师岗位能力要求\\n后端岗位对工程能力的要求包括分层设计、"
                + "单元测试与接口文档；熟悉 Spring Boot 与 MySQL。";

        double onTopic = HybridRanker.charCoverage("Java 后端岗位需要掌握哪些技能？", corpus);
        double offTopic = HybridRanker.charCoverage("帮我写一首诗", corpus);

        assertTrue(onTopic >= 0.7, "相关问句的字符覆盖应明显偏高，实际 " + onTopic);
        assertTrue(offTopic <= 0.4, "跑题问句的字符覆盖应偏低，实际 " + offTopic);
        assertTrue(onTopic > offTopic, "相关问句覆盖度必须高于跑题问句");
    }

    @Test
    void charCoverageIgnoresStopCharsAndPunctuation() {
        assertEquals(0.0, HybridRanker.charCoverage("", "任意正文"), 1e-9);
        assertEquals(0.0, HybridRanker.charCoverage("的了呢吗？", "任意正文"), 1e-9);
        // 「岗位」两个字都在正文里 → 1.0；标点与虚词不参与分母。
        assertEquals(1.0, HybridRanker.charCoverage("岗位？", "后端岗位能力"), 1e-9);
    }
}
'''
io.open(p, 'w', encoding='utf-8', newline='\n').write(body + add)
print('tests appended')
