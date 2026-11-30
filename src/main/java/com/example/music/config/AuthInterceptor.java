package com.example.music.config;

import com.example.music.service.TokenService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;

/**
 * 登录拦截器：/api/** 下的所有接口都必须带有效 token 才能访问。
 *
 * <p>改造前：每个接口都从请求里读客户端自己传来的 userId，随便改个数字就能看别人的收藏/历史/评论，
 * 等于完全没有防护。改造后：userId 只从 token 里解析，客户端改不了。</p>
 *
 * <p>token 三种带法（任选其一）：</p>
 * <ul>
 *     <li>请求头 {@code Authorization: Bearer xxx}（前端 axios 默认用这个）</li>
 *     <li>请求头 {@code X-Auth-Token: xxx}</li>
 *     <li>URL 参数 {@code ?token=xxx}（给 &lt;a&gt; 下载、&lt;audio&gt; 这类没法加请求头的地方用）</li>
 * </ul>
 *
 * <p>静态资源（/uploads、/music、/js）不走这个拦截器，否则浏览器播放音频时没法带请求头。</p>
 */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final TokenService tokenService;

    public AuthInterceptor(TokenService tokenService) {
        this.tokenService = tokenService;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler)
            throws IOException {
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())) {
            return true;
        }

        String token = request.getHeader("Authorization");
        if (token == null || token.isBlank()) {
            token = request.getHeader("X-Auth-Token");
        }
        if (token == null || token.isBlank()) {
            token = request.getParameter("token");
        }

        Integer userId = tokenService.verify(token);
        if (userId == null) {
            writeUnauthorized(response, token != null && !token.isBlank());
            return false;
        }
        request.setAttribute(AuthContext.ATTR, userId);
        return true;
    }

    private void writeUnauthorized(HttpServletResponse response, boolean hadToken) throws IOException {
        response.setStatus(HttpStatus.UNAUTHORIZED.value());
        response.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        String msg = hadToken ? "登录已失效，请重新登录" : "请先登录";
        response.getWriter().write("{\"code\":401,\"msg\":\"" + msg + "\",\"data\":null}");
    }
}
