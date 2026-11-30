package com.example.music;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * 云端首次启动时自动建表并导入初始数据。
 *
 * 背景：部署到 Render 之后，数据库（Aiven MySQL）是空的，而我这边网络连不上 Aiven 的 23382 端口，
 * 没法用 Navicat/mysql 客户端手动导入 sql/cloud_init.sql。所以把脚本打进了 jar
 * （src/main/resources/db/cloud_schema.sql），应用启动时自己检查：只要 t_song 表不存在，
 * 就把整份脚本执行一遍（建 10 张表 + 4 个视图 + 种子数据）。
 *
 * 幂等：表已存在就什么都不做，重启不会重复导入。
 * 容错：整段 try/catch，数据库连不上时只打印日志，绝不阻断启动（否则云端会反复重启、网页 502）。
 */
@Component
@Order(1)
public class DatabaseInitializerRunner implements CommandLineRunner {

    private static final String TABLE_EXISTS_SQL =
            "SELECT COUNT(*) FROM information_schema.tables "
                    + "WHERE table_schema = DATABASE() AND table_name = 't_song'";

    private final JdbcTemplate jdbcTemplate;

    public DatabaseInitializerRunner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        try {
            Integer exists = jdbcTemplate.queryForObject(TABLE_EXISTS_SQL, Integer.class);
            if (exists != null && exists > 0) {
                return;
            }
            System.out.println("[初始化] 未发现数据表，开始自动建库并导入初始数据……");

            ClassPathResource script = new ClassPathResource("db/cloud_schema.sql");
            if (!script.exists()) {
                System.out.println("[初始化] 跳过：classpath 中找不到 db/cloud_schema.sql");
                return;
            }
            jdbcTemplate.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
                org.springframework.jdbc.datasource.init.ScriptUtils.executeSqlScript(
                        connection, new EncodedResource(script, StandardCharsets.UTF_8));
                return null;
            });

            Integer songs = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM t_song", Integer.class);
            System.out.println("[初始化] 完成，共导入 " + songs + " 首歌曲。");
        } catch (Exception e) {
            System.out.println("[初始化] 跳过：数据库暂时不可用或初始化失败（" + e.getMessage() + "）");
        }
    }
}
