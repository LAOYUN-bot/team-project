package cn.zjnu.a02.app.seed;

import java.sql.Connection;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import cn.zjnu.a02.common.db.Db;

/**
 * 参考数据播种器：只在空库时执行一次，避免 H2 文件库重启时重复 INSERT 或覆盖管理员配置。
 */
@Component
public class ReferenceDataSeeder {

    private static final Logger log = LoggerFactory.getLogger(ReferenceDataSeeder.class);

    private final Db db;
    private final DataSource dataSource;

    public ReferenceDataSeeder(Db db, DataSource dataSource) {
        this.db = db;
        this.dataSource = dataSource;
    }

    @Order(1)
    @EventListener(ApplicationReadyEvent.class)
    public void seed() {
        long roles = db.count("SELECT COUNT(*) FROM sys_role");
        if (roles > 0) {
            log.info("参考数据已存在，跳过 reference.sql");
            return;
        }
        try (Connection connection = dataSource.getConnection()) {
            ScriptUtils.executeSqlScript(connection, new ClassPathResource("db/reference.sql"));
            log.info("参考数据播种完成（reference.sql）");
        } catch (Exception e) {
            log.error("参考数据播种失败：{}", e.getMessage(), e);
            throw new IllegalStateException("参考数据初始化失败", e);
        }
    }
}
