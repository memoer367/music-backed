package com.example.music.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 短信验证码的生成 / 校验。
 * 验证码落在 t_verify_code 表里（表结构见 sql/add_phone_login.sql），带有效期、防重发、防爆破。
 */
@Service
public class VerifyCodeService {

    /** 验证码有效期（分钟） */
    public static final int TTL_MINUTES = 5;
    /** 同一手机号同一场景的最小重发间隔（秒） */
    public static final int RESEND_SECONDS = 60;
    /** 同一手机号每小时最多发几条 */
    public static final int MAX_PER_HOUR = 5;
    /** 同一条验证码最多允许校验几次（防爆破） */
    public static final int MAX_ATTEMPTS = 5;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private SmsService smsService;

    private final SecureRandom random = new SecureRandom();

    /** 生成 6 位数字验证码：先做频率校验，再入库，最后交给 SmsService 发送 */
    public Map<String, Object> send(String phone, String scene) {
        // 1) 60 秒内不许重复发
        Integer recent = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_verify_code WHERE phone = ? AND scene = ? " +
                        "AND create_time > DATE_SUB(NOW(), INTERVAL ? SECOND)",
                Integer.class, phone, scene, RESEND_SECONDS);
        if (recent != null && recent > 0) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "验证码发得太频繁了，" + RESEND_SECONDS + " 秒后再试");
        }

        // 2) 一小时上限
        Integer hourly = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_verify_code WHERE phone = ? " +
                        "AND create_time > DATE_SUB(NOW(), INTERVAL 1 HOUR)",
                Integer.class, phone);
        if (hourly != null && hourly >= MAX_PER_HOUR) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "该手机号 1 小时内最多获取 " + MAX_PER_HOUR + " 次验证码");
        }

        // 3) 生成 + 入库（校验时只认最新一条）
        String code = String.format("%06d", random.nextInt(1000000));
        jdbcTemplate.update(
                "INSERT INTO t_verify_code (phone, code, scene, expire_time, used) " +
                        "VALUES (?, ?, ?, DATE_ADD(NOW(), INTERVAL ? MINUTE), 0)",
                phone, code, scene, TTL_MINUTES);

        // 4) 发送（模拟模式只打印到控制台）
        smsService.send(phone, code, scene);

        // 顺手清理一天前的过期记录，避免表无限增长
        try {
            jdbcTemplate.update("DELETE FROM t_verify_code WHERE create_time < DATE_SUB(NOW(), INTERVAL 1 DAY)");
        } catch (Exception ignored) {
            // 清理失败不影响主流程
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("expireSeconds", TTL_MINUTES * 60);
        data.put("resendSeconds", RESEND_SECONDS);
        if (smsService.isMock()) {
            // 模拟模式把验证码直接回给前端，方便演示；接了真实短信后这里不会再有 devCode
            data.put("devCode", code);
        }
        return data;
    }

    /** 校验验证码：不通过直接抛 400；通过则把这条码标记为已使用 */
    public void verify(String phone, String code, String scene) {
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT id, code, expire_time, used, fail_count FROM t_verify_code " +
                        "WHERE phone = ? AND scene = ? ORDER BY id DESC LIMIT 1",
                phone, scene);

        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请先获取验证码");
        }

        Map<String, Object> row = rows.get(0);
        int id = ((Number) row.get("id")).intValue();
        String stored = (String) row.get("code");
        int used = ((Number) row.get("used")).intValue();
        int fails = row.get("fail_count") == null ? 0 : ((Number) row.get("fail_count")).intValue();

        if (used == 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "该验证码已使用，请重新获取");
        }
        if (fails >= MAX_ATTEMPTS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "验证码错误次数过多，请重新获取");
        }

        Integer expiredFlag = jdbcTemplate.queryForObject(
                "SELECT CASE WHEN expire_time < NOW() THEN 1 ELSE 0 END FROM t_verify_code WHERE id = ?",
                Integer.class, id);
        if (expiredFlag != null && expiredFlag == 1) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "验证码已过期，请重新获取");
        }

        if (!stored.equals(code)) {
            jdbcTemplate.update("UPDATE t_verify_code SET fail_count = fail_count + 1 WHERE id = ?", id);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "验证码不正确");
        }

        jdbcTemplate.update("UPDATE t_verify_code SET used = 1 WHERE id = ?", id);
    }
}
