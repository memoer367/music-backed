package com.example.music.config;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/**
 * 取「当前登录用户」。
 *
 * <p>userId 由 {@link AuthInterceptor} 校验 token 后放进 request 属性，
 * 控制器只从这里拿，不再接受前端传的 userId，从根上避免"改个数字就能看别人数据"。</p>
 */
public final class AuthContext {

    /** request 属性名 */
    public static final String ATTR = "authUserId";

    private AuthContext() {
    }

    /** 当前登录用户 id；理论上拦截器已经保证了非空，这里留个兜底 */
    public static int userId(HttpServletRequest request) {
        Object value = request == null ? null : request.getAttribute(ATTR);
        if (value instanceof Integer id) {
            return id;
        }
        if (value instanceof Number n) {
            return n.intValue();
        }
        throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "请先登录");
    }

    /** 可能为 null 的版本（给 /api/auth/me 这类需要自己判断的地方用） */
    public static Integer userIdOrNull(HttpServletRequest request) {
        Object value = request == null ? null : request.getAttribute(ATTR);
        if (value instanceof Integer id) {
            return id;
        }
        if (value instanceof Number n) {
            return n.intValue();
        }
        return null;
    }
}
