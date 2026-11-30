package com.example.music.controller;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 部署健康检查（不需要登录）。
 *
 * 用途：云端部署后，我（和用户）没法直接连数据库，只能通过这个接口判断
 * 「Render 能不能连到 Aiven MySQL」以及「表建出来没有」。
 *
 * 访问 http://.../health 会返回类似：
 *   {"ok":true,"db":true,"songs":8,"time":"2026-01-01T12:00:00"}
 *   {"ok":false,"db":false,"error":"...","time":"..."}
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
        try {
            Integer songs = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM t_song", Integer.class);
            Integer users = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM t_user", Integer.class);
            result.put("ok", true);
            result.put("db", true);
            result.put("songs", songs);
            result.put("users", users);
        } catch (Exception e) {
            result.put("ok", false);
            result.put("db", false);
            result.put("error", rootMessage(e));
        }
        result.put("time", LocalDateTime.now().format(DateTimeFormatter.ISO_LOCAL_DATE_TIME));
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
