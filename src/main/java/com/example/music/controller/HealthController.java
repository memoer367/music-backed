package com.example.music.controller;

import com.example.music.DatabaseInitializerRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 部署健康检查（不需要登录）。
 *
 * 用途：云端部署后没法直接连数据库，只能通过这个接口判断
 * 「Render 能不能连到 Aiven MySQL」「表建出来没有」「初始化脚本哪条语句失败了」。
 *
 * 访问 http://.../health 会返回类似：
 *   {"ok":true,"db":true,"tables":14,"songs":8,"users":3,
 *    "init":"就绪：8 首歌 / 3 个用户，语句失败 0 条","initErrors":[],"time":"..."}
 */
@RestController
public class HealthController {

    private final JdbcTemplate jdbcTemplate;

    public HealthController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("init", DatabaseInitializerRunner.getLastStatus());
        List<String> errors = DatabaseInitializerRunner.getLastErrors();
        result.put("initErrors", errors.size() > 5 ? errors.subList(0, 5) : errors);
        try {
            Integer tables = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE()",
                    Integer.class);
            Integer songs = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM t_song", Integer.class);
            Integer users = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM t_user", Integer.class);
            result.put("ok", true);
            result.put("db", true);
            result.put("tables", tables);
            result.put("songs", songs);
            result.put("users", users);
            // 数据库自己的当前时间与会话时区：云端排查"时间差 8 小时"用
            result.put("dbNow", jdbcTemplate.queryForObject(
                    "SELECT DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s')", String.class));
            result.put("dbTimeZone", jdbcTemplate.queryForObject(
                    "SELECT @@session.time_zone", String.class));
        } catch (Exception e) {
            result.put("ok", false);
            result.put("db", false);
            result.put("error", rootMessage(e));
        }
        result.put("time", LocalDateTime.now(ZoneId.of("Asia/Shanghai"))
                .format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
        return result;
    }

    private String rootMessage(Throwable e) {
        Throwable cause = e;
        while (cause.getCause() != null && cause.getCause() != cause) {
            cause = cause.getCause();
        }
        String msg = cause.getMessage();
        if (msg == null) {
            msg = cause.getClass().getName();
        }
        return cause.getClass().getSimpleName() + ": " + msg;
    }
}
