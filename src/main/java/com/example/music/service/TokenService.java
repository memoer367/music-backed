package com.example.music.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 登录令牌（token）的签发与校验。
 *
 * <p>为什么不用数据库表存 token：不需要建表、不需要 root 执行 DDL，
 * 令牌本身是「userId + 过期时间 + HMAC-SHA256 签名」，
 * 服务端拿到后重新算一遍签名就知道有没有被伪造。</p>
 *
 * <p>格式：{base64url(userId:过期秒数)}.{base64url(hmac)}</p>
 *
 * <p>退出登录时把 token 放进内存黑名单（重启后清空，只影响"退出那一刻之前"的令牌，
 * 令牌本身 7 天后也会过期）。</p>
 */
@Service
public class TokenService {

    private static final String HMAC_ALG = "HmacSHA256";
    private static final String DEV_SECRET = "music-app-dev-secret-please-change";
    private static final int MAX_REVOKED = 10000;

    private final byte[] secret;
    private final long ttlSeconds;
    private final Set<String> revoked = ConcurrentHashMap.newKeySet();

    public TokenService(@Value("${app.auth.secret:}") String secret,
                        @Value("${app.auth.ttl-hours:168}") long ttlHours) {
        String s = secret == null ? "" : secret.trim();
        if (s.isEmpty()) {
            s = DEV_SECRET;
            System.out.println("[安全] app.auth.secret 未配置，正在使用默认密钥（仅适合本地演示，"
                    + "部署到公网请改成随机串：application.properties 里的 app.auth.secret）");
        }
        this.secret = s.getBytes(StandardCharsets.UTF_8);
        this.ttlSeconds = Math.max(1, ttlHours) * 3600L;
    }

    /** 给某个用户签发 token */
    public String issue(int userId) {
        long expire = System.currentTimeMillis() / 1000 + ttlSeconds;
        String payload = userId + ":" + expire;
        String encodedPayload = b64(payload.getBytes(StandardCharsets.UTF_8));
        return encodedPayload + "." + b64(sign(encodedPayload));
    }

    /** 校验 token，通过返回 userId，不通过返回 null */
    public Integer verify(String token) {
        String t = clean(token);
        if (t.isEmpty() || revoked.contains(t)) {
            return null;
        }
        int dot = t.indexOf('.');
        if (dot <= 0 || dot == t.length() - 1) {
            return null;
        }
        String payload = t.substring(0, dot);
        String signature = t.substring(dot + 1);

        String expected = b64(sign(payload));
        if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                signature.getBytes(StandardCharsets.UTF_8))) {
            return null;
        }
        try {
            String raw = new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8);
            int split = raw.indexOf(':');
            if (split <= 0) {
                return null;
            }
            int userId = Integer.parseInt(raw.substring(0, split));
            long expire = Long.parseLong(raw.substring(split + 1));
            if (expire * 1000L < System.currentTimeMillis()) {
                return null;
            }
            return userId;
        } catch (Exception e) {
            return null;
        }
    }

    /** 退出登录：把 token 拉黑 */
    public void revoke(String token) {
        String t = clean(token);
        if (t.isEmpty()) {
            return;
        }
        if (revoked.size() > MAX_REVOKED) {
            revoked.clear();
        }
        revoked.add(t);
    }

    /** 剩余有效期（秒），给前端显示用 */
    public long getTtlSeconds() {
        return ttlSeconds;
    }

    /** 从 Authorization: Bearer xxx / X-Auth-Token 里取 */
    public static String clean(String token) {
        if (token == null) {
            return "";
        }
        String t = token.trim();
        if (t.regionMatches(true, 0, "Bearer ", 0, 7)) {
            t = t.substring(7).trim();
        }
        return t;
    }

    private byte[] sign(String data) {
        try {
            Mac mac = Mac.getInstance(HMAC_ALG);
            mac.init(new SecretKeySpec(secret, HMAC_ALG));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("计算 token 签名失败", e);
        }
    }

    private static String b64(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /** 仅用于日志/调试，不要在接口里直接返回密钥 */
    public Map<String, Object> describe() {
        return Map.of("ttlSeconds", ttlSeconds, "algo", HMAC_ALG, "revoked", revoked.size());
    }
}
