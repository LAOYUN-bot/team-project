package cn.zjnu.a02.app.seed;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import cn.zjnu.a02.common.db.Db;

/**
 * 兼容已存在的 H2 文件库：schema.sql 只负责新库，老库在启动时补齐新增列/表。
 */
@Component
public class SchemaMigration {

    private static final Logger log = LoggerFactory.getLogger(SchemaMigration.class);

    private final Db db;

    public SchemaMigration(Db db) {
        this.db = db;
    }

    @Order(0)
    @EventListener(ApplicationReadyEvent.class)
    public void migrate() {
        ensureColumn("kb_doc_ref", "job_code", "VARCHAR(32)");
        ensureColumn("kb_doc_ref", "skill_codes", "VARCHAR(500)");
        ensureColumn("kb_doc_ref", "source_url", "VARCHAR(500)");
        ensureColumn("kb_doc_ref", "author", "VARCHAR(200)");
        ensureColumn("kb_doc_ref", "retrieved_at", "VARCHAR(32)");
        ensureColumn("kb_doc_ref", "license", "VARCHAR(100)");
        if (!columnExists("career_path", "target_months")) {
            db.update("ALTER TABLE career_path ADD COLUMN target_months INT");
            log.info("已补充 career_path.target_months");
        }
        if (db.count("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME)='path_generation'") == 0) {
            db.update("""
                    CREATE TABLE path_generation (
                      id            BIGINT AUTO_INCREMENT PRIMARY KEY,
                      user_id       BIGINT      NOT NULL,
                      target_job_id BIGINT,
                      target_months INT,
                      status        VARCHAR(16) NOT NULL DEFAULT 'RUNNING',
                      path_id       BIGINT,
                      error         VARCHAR(500),
                      started_at    TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
                      finished_at   TIMESTAMP
                    )
                    """);
            db.update("CREATE INDEX IF NOT EXISTS idx_pathgen_user ON path_generation(user_id, id)");
            log.info("已创建 path_generation 表");
        }
        if (db.count("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE LOWER(TABLE_NAME)='match_result'") == 0) {
            db.update("""
                    CREATE TABLE match_result (
                      id             BIGINT AUTO_INCREMENT PRIMARY KEY,
                      user_id        BIGINT       NOT NULL,
                      job_id         BIGINT       NOT NULL,
                      radar_version  INT          NOT NULL,
                      score          DECIMAL(5,1) NOT NULL,
                      level          VARCHAR(16)  NOT NULL,
                      summary        VARCHAR(1000),
                      evidence_json  CLOB         NOT NULL,
                      provider       VARCHAR(32),
                      model          VARCHAR(64),
                      prompt_version VARCHAR(24),
                      created_at     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            log.info("已创建 match_result 表");
        }
    }

    private void ensureColumn(String table, String column, String type) {
        if (!columnExists(table, column)) {
            db.update("ALTER TABLE " + table + " ADD COLUMN " + column + " " + type);
            log.info("已补充 {}.{}", table, column);
        }
    }

    private boolean columnExists(String table, String column) {
        return db.count("""
                SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS
                 WHERE LOWER(TABLE_NAME)=? AND LOWER(COLUMN_NAME)=?
                """, table.toLowerCase(), column.toLowerCase()) > 0;
    }
}
