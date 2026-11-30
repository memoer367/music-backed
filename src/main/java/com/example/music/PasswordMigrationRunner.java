package com.example.music;

import org.springframework.boot.CommandLineRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;

@Component
@Order(2) // 排在 DatabaseInitializerRunner（@Order(1)）之后：先自动建表，再迁移密码
public class PasswordMigrationRunner implements CommandLineRunner {

    private final JdbcTemplate jdbcTemplate;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public PasswordMigrationRunner(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public void run(String... args) {
        // 启动时把仍是明文的旧密码升级为 BCrypt 哈希。
        // 幂等：BCrypt 哈希以 "$2" 开头，已经加密过的会自动跳过，重复启动不会二次加密。
        //
        // 注意：这里必须整段 try/catch。CommandLineRunner 一旦抛异常，Spring Boot 会判定启动失败并退出进程
        // （云端表现就是容器反复重启、网页 502）。启动阶段的数据库偶发连不上不该让整个站点起不来，
        // 记一条日志跳过即可，等数据库恢复后下次启动会自动补上。
        try {
            List<Map<String, Object>> users = jdbcTemplate.queryForList(
                    "SELECT user_id, password FROM t_user");
            for (Map<String, Object> u : users) {
                int userId = ((Number) u.get("user_id")).intValue();
                String pwd = (String) u.get("password");
                if (pwd != null && !pwd.startsWith("$2")) {
                    String hash = encoder.encode(pwd);
                    jdbcTemplate.update("UPDATE t_user SET password = ? WHERE user_id = ?", hash, userId);
                    System.out.println("已迁移用户 " + userId + " 的密码为 BCrypt 哈希");
                }
            }
        } catch (Exception e) {
            System.out.println("[密码迁移] 跳过：数据库暂时不可用（" + e.getMessage() + "）");
        }
    }
}