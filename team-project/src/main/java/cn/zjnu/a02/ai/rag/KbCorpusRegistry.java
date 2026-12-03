package cn.zjnu.a02.ai.rag;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;

import cn.zjnu.a02.common.db.Db;

/**
 * 语料自动登记（把「资料文件」变成「可检索的知识库文档」）。
 *
 * <p>背景：{@link RagService#ingest()} 只处理 {@code kb_doc_ref} 中已登记的 code，
 * 而 {@code kb_doc_ref} 过去靠 {@code data.sql} 手工插入——新增一份资料要改 SQL、
 * 改文档、再重启，容易漏登记（漏了不会报错，只是检索不到）。
 *
 * <p>现在改为「文件即登记」：启动时扫描 {@code classpath:kb/**}{@code /*.md}，
 * 文件名（去掉 {@code .md}）就是 code，文件首个 {@code # } 标题就是 title，
 * 目录名决定 category（{@code kb/external/} 下的外部资料按文件名前缀再细分）。
 * 已登记的 code 不覆盖，因此可以安全地重复启动。
 *
 * <p>这样「把新搜到的文档加入知识库」只需要：把 Markdown 放进
 * {@code src/main/resources/kb/external/}，重启后自动切块、向量化并参与检索。
 */
@Component
public class KbCorpusRegistry {

    private static final Logger log = LoggerFactory.getLogger(KbCorpusRegistry.class);

    private static final String[] PATTERNS = {
            "classpath*:kb/*.md",
            "classpath*:kb/external/*.md"
    };

    private final Db db;
    private final PathMatchingResourcePatternResolver resolver = new PathMatchingResourcePatternResolver();

    public KbCorpusRegistry(Db db) {
        this.db = db;
    }

    /** 登记未被登记过的语料文件，返回新登记数量。 */
    public int ensureRegistered() {
        int added = 0;
        for (String pattern : PATTERNS) {
            Resource[] resources;
            try {
                resources = resolver.getResources(pattern);
            } catch (IOException e) {
                log.warn("扫描语料失败（{}）：{}", pattern, e.getMessage());
                continue;
            }
            for (Resource resource : resources) {
                String filename = resource.getFilename();
                if (filename == null || !filename.endsWith(".md")) {
                    continue;
                }
                String code = filename.substring(0, filename.length() - 3);
                if (exists(code)) {
                    continue;
                }
                String text = read(resource);
                if (text == null) {
                    continue;
                }
                String title = firstHeading(text, code);
                Meta meta = parseMeta(text);
                String source = meta.sourceTitle() != null
                        ? "外部公开资料（" + meta.sourceTitle() + "，文件 " + filename + "）"
                        : resource.getDescription().contains("/external/")
                                ? "外部公开资料（" + filename + "，来源与许可见文首）"
                                : "内置语料（" + filename + "）";
                db.insert("INSERT INTO kb_doc_ref(code, title, source, category, job_code, skill_codes,"
                                + " source_url, author, retrieved_at, license, chunk_count, updated_at)"
                                + " VALUES (?,?,?,?,?,?,?,?,?,?,0,CURRENT_TIMESTAMP)",
                        code, title, source, category(code),
                        meta.jobCode(), meta.skillCodes(), meta.sourceUrl(),
                        meta.author(), meta.retrievedAt(), meta.license());
                added++;
                log.info("语料登记：{}（{}，岗位 {}）", code, title, meta.jobCode());
            }
        }
        return added;
    }

    private boolean exists(String code) {
        return db.count("SELECT COUNT(*) FROM kb_doc_ref WHERE code=?", code) > 0;
    }

    private String read(Resource resource) {
        try (InputStream in = resource.getInputStream()) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.warn("读取语料失败（{}）：{}", resource.getFilename(), e.getMessage());
            return null;
        }
    }

    private static String firstHeading(String text, String fallback) {
        boolean inMeta = false;
        boolean metaDone = false;
        for (String line : text.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.equals("---")) {
                if (!metaDone && !inMeta) {
                    inMeta = true;
                } else if (inMeta) {
                    inMeta = false;
                    metaDone = true;
                }
                continue;
            }
            if (inMeta) {
                continue;
            }
            if (trimmed.startsWith("# ")) {
                return trimmed.substring(2).trim();
            }
            break;
        }
        return fallback;
    }

    /** 解析 Markdown 文首的 YAML front matter；没有或格式不完整时返回空元数据。 */
    private static Meta parseMeta(String text) {
        Map<String, String> values = new LinkedHashMap<>();
        String[] lines = text.split("\n");
        boolean inMeta = false;
        boolean closed = false;
        for (String line : lines) {
            String trimmed = line.trim();
            if (trimmed.isEmpty()) {
                continue;
            }
            if (trimmed.equals("---")) {
                if (!inMeta) {
                    inMeta = true;
                } else {
                    closed = true;
                    break;
                }
                continue;
            }
            if (!inMeta) {
                break;
            }
            int colon = trimmed.indexOf(':');
            if (colon <= 0) {
                continue;
            }
            String key = trimmed.substring(0, colon).trim().toLowerCase();
            String value = trimmed.substring(colon + 1).trim();
            if (value.length() >= 2
                    && ((value.startsWith("\"") && value.endsWith("\""))
                    || (value.startsWith("'") && value.endsWith("'")))) {
                value = value.substring(1, value.length() - 1);
            }
            values.put(key, value);
        }
        if (!closed) {
            return Meta.empty();
        }
        return new Meta(blankToNull(values.get("job_code")),
                blankToNull(values.get("skill_codes")),
                blankToNull(values.get("source_title")),
                blankToNull(values.get("source_url")),
                blankToNull(values.get("author")),
                blankToNull(values.get("retrieved_at")),
                blankToNull(values.get("license")));
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }

    private record Meta(String jobCode, String skillCodes, String sourceTitle, String sourceUrl,
                        String author, String retrievedAt, String license) {
        static Meta empty() {
            return new Meta(null, null, null, null, null, null, null);
        }
    }

    /**
     * 目录/前缀 → 分类。
     *
     * <p>分类只影响界面筛选与评测分组，不影响检索打分；未知前缀统一归为「资料」。
     */
    private static String category(String code) {
        if (code.startsWith("KB_JD") || code.startsWith("EX_JD")) {
            return "岗位";
        }
        if (code.startsWith("KB_POLICY") || code.startsWith("EX_POLICY")) {
            return "政策";
        }
        if (code.startsWith("KB_TREND") || code.startsWith("EX_TREND")) {
            return "趋势";
        }
        if (code.startsWith("KB_ETHICS") || code.startsWith("EX_ETHICS")) {
            return "伦理";
        }
        if (code.startsWith("EX_SKILL")) {
            return "技能标准";
        }
        return "资料";
    }

    /** 列出当前登记的全部语料，供自检与界面展示。 */
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> rows = new ArrayList<>(db.list(
                "SELECT code, title, source, category, job_code, skill_codes, source_url,"
                        + " author, retrieved_at, license, chunk_count FROM kb_doc_ref ORDER BY id"));
        return rows;
    }
}
