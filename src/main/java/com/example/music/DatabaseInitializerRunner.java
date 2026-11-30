package com.example.music;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.stream.Collectors;

/**
 * 云端首次启动时自动建表 + 导入初始数据。
 *
 * 背景：部署到 Render 之后数据库（Aiven MySQL）是空的，而我这边网络连不上 Aiven 的 23382 端口，
 * 没法用 Navicat/mysql 客户端手动导入 sql/cloud_init.sql。于是把脚本拆成两份打进 jar：
 *   src/main/resources/db/cloud_schema.sql —— 10 张表 + 4 个视图
 *   src/main/resources/db/cloud_seed.sql   —— 52 条初始数据 + AUTO_INCREMENT 对齐
 * 应用启动时自己检查、自己补：缺表就建表，表空了就灌数据。
 *
 * 设计要点：
 *   1. 幂等：表和数据都在时什么都不做，重启不会重复导入。
 *   2. 逐条执行 + 逐条 try/catch：某一条 DDL/INSERT 失败不会阻断后面的语句，失败原因记进 lastErrors，
 *      可通过 GET /health 看到（云端没法看控制台日志时这是唯一的排错窗口）。
 *   3. 整段 try/catch：数据库连不上时只打印日志，绝不阻断启动（否则云端会反复重启、网页 502）。
 */
@Component
@Order(1)
public class DatabaseInitializerRunner implements CommandLineRunner {

    /** 期望存在的表，缺任何一张就重跑建表脚本。 */
    private static final List<String> EXPECTED_TABLES = Arrays.asList(
            "t_user", "t_song", "t_playlist", "t_playlist_song", "t_play_history",
            "t_favorite", "t_comment", "t_download", "t_song_stat", "t_verify_code");

    private final JdbcTemplate jdbcTemplate;

    /** 最近一次初始化的结果，给 /health 用。 */
    private static volatile String lastStatus = "未执行";
    private static volatile List<String> lastErrors = Collections.emptyList();

    public DatabaseInitializerRunner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public static String getLastStatus() {
        return lastStatus;
    }

    public static List<String> getLastErrors() {
        return lastErrors;
    }

    @Override
    public void run(String... args) {
        List<String> errors = new ArrayList<>();
        try {
            Set<String> existing = currentTables();
            List<String> missing = EXPECTED_TABLES.stream()
                    .filter(t -> !existing.contains(t))
                    .collect(Collectors.toList());

            if (!missing.isEmpty()) {
                lastStatus = "缺表 " + missing + "，执行建表脚本…";
                System.out.println("[初始化] " + lastStatus);
                runScript("db/cloud_schema.sql", errors);
            }

            Integer songs = countOrZero("t_song");
            Integer users = countOrZero("t_user");
            if (songs == 0 && users == 0) {
                lastStatus = "数据为空，导入初始数据…";
                System.out.println("[初始化] " + lastStatus);
                runScript("db/cloud_seed.sql", errors);
                songs = countOrZero("t_song");
                users = countOrZero("t_user");
            }

            lastErrors = Collections.unmodifiableList(errors);
            lastStatus = String.format("就绪：%d 首歌 / %d 个用户，语句失败 %d 条",
                    songs, users, errors.size());
            System.out.println("[初始化] " + lastStatus);
        } catch (Exception e) {
            lastErrors = Collections.unmodifiableList(errors);
            lastStatus = "异常中止：" + e.getClass().getSimpleName() + ": " + e.getMessage();
            System.out.println("[初始化] 跳过：数据库暂时不可用或初始化失败（" + e.getMessage() + "）");
        }
    }

    /** 逐条执行脚本，失败不中断，原因收进 errors。 */
    private void runScript(String classpath, List<String> errors) throws Exception {
        ClassPathResource resource = new ClassPathResource(classpath);
        if (!resource.exists()) {
            errors.add(classpath + " 不在 classpath 中");
            return;
        }
        String sql;
        try (java.io.InputStream in = resource.getInputStream()) {
            // 注意：不能用 resource.getFile()，脚本被打进 jar 之后拿不到文件路径
            sql = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        List<String> statements = split(sql);
        int index = 0;
        for (String statement : statements) {
            index++;
            try {
                jdbcTemplate.execute(statement);
            } catch (Exception e) {
                String head = statement.length() > 120 ? statement.substring(0, 120) + "…" : statement;
                String reason = e.getMessage() == null ? e.getClass().getName() : e.getMessage();
                errors.add("第 " + index + " 条失败（" + head.replaceAll("\\s+", " ") + "）→ " + reason);
            }
        }
        System.out.println("[初始化] " + classpath + " 执行完毕，共 " + statements.size() + " 条语句");
    }

    private Set<String> currentTables() {
        Set<String> tables = new HashSet<>();
        List<String> rows = jdbcTemplate.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = DATABASE()",
                String.class);
        for (String t : rows) {
            tables.add(t.toLowerCase());
        }
        return tables;
    }

    private Integer countOrZero(String table) {
        try {
            Integer n = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + table, Integer.class);
            return n == null ? 0 : n;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 把整份 SQL 拆成单条语句：跳过 -- 行注释和 /* *\/ 块注释，识别 ' " ` 三种引号（含 \ 转义与 '' 双写），
     * 只在引号外的 ; 处切分。脚本里没有 DELIMITER / 存储过程，这个拆分器够用。
     */
    static List<String> split(String sql) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        int i = 0;
        int n = sql.length();
        while (i < n) {
            char c = sql.charAt(i);
            if (c == '-' && i + 1 < n && sql.charAt(i + 1) == '-') {
                while (i < n && sql.charAt(i) != '\n') {
                    i++;
                }
                continue;
            }
            if (c == '/' && i + 1 < n && sql.charAt(i + 1) == '*') {
                int end = sql.indexOf("*/", i + 2);
                i = end < 0 ? n : end + 2;
                continue;
            }
            if (c == '\'' || c == '"' || c == '`') {
                char quote = c;
                current.append(c);
                i++;
                while (i < n) {
                    char d = sql.charAt(i);
                    current.append(d);
                    i++;
                    if (d == '\\' && quote != '`' && i < n) {
                        current.append(sql.charAt(i));
                        i++;
                        continue;
                    }
                    if (d == quote) {
                        if (i < n && sql.charAt(i) == quote) {
                            current.append(quote);
                            i++;
                            continue;
                        }
                        break;
                    }
                }
                continue;
            }
            if (c == ';') {
                String statement = current.toString().trim();
                if (!statement.isEmpty()) {
                    result.add(statement);
                }
                current.setLength(0);
                i++;
                continue;
            }
            current.append(c);
            i++;
        }
        String tail = current.toString().trim();
        if (!tail.isEmpty()) {
            result.add(tail);
        }
        return result;
    }
}
