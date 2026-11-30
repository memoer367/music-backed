package com.example.music.controller;

import com.example.music.config.AuthContext;
import com.example.music.service.SmsService;
import com.example.music.service.TokenService;
import com.example.music.service.VerifyCodeService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 注册 / 登录接口。账号信息存 t_user 表。
 *
 * <p>支持两种登录方式：</p>
 * <ul>
 *     <li>账号密码：POST /api/auth/login        {username, password}   （username 也可以填手机号）</li>
 *     <li>手机验证码：POST /api/auth/phone-login {phone, code}</li>
 * </ul>
 * <p>注册：</p>
 * <ul>
 *     <li>账号密码：POST /api/auth/register      {username, password}</li>
 *     <li>手机号：  POST /api/auth/phone-register{phone, code, username, password}</li>
 * </ul>
 * <p>发验证码：POST /api/auth/send-code {phone, scene=login|register}</p>
 */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    /** 中国大陆手机号 */
    private static final String PHONE_REGEX = "^1[3-9]\\d{9}$";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private VerifyCodeService verifyCodeService;

    @Autowired
    private SmsService smsService;

    @Autowired
    private TokenService tokenService;

    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    /** 缓存“t_user 是否已经有 phone 列”的检查结果 */
    private Boolean phoneColumnReady = null;

    // ==================================================================
    //  小工具
    // ==================================================================

    private static String str(Map<String, String> body, String key) {
        if (body == null) return "";
        String v = body.get(key);
        return v == null ? "" : v.trim();
    }

    private static Map<String, Object> reply(int code, String msg, Map<String, Object> data) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("code", code);
        r.put("msg", msg);
        r.put("data", data);
        return r;
    }

    /**
     * 登录 / 注册成功后返回给前端的数据：用户信息 + 登录令牌。
     *
     * <p>令牌之后每个请求都要放在 {@code Authorization: Bearer <token>} 里，
     * 服务端从令牌解出 userId —— 前端再也传不了"别人的 userId"。</p>
     */
    private Map<String, Object> loginData(Map<String, Object> row) {
        int userId = ((Number) row.get("user_id")).intValue();
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", userId);
        data.put("username", row.get("username"));
        data.put("role", row.get("role"));
        data.put("token", tokenService.issue(userId));
        data.put("expiresIn", tokenService.getTtlSeconds());
        return data;
    }

    /** 注册这种"手里还没有整行数据"的场景用这个 */
    private Map<String, Object> loginData(Integer userId, String username) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", userId);
        data.put("username", username);
        data.put("role", "USER");
        data.put("token", userId == null ? null : tokenService.issue(userId));
        data.put("expiresIn", tokenService.getTtlSeconds());
        return data;
    }

    /** 检查数据库有没有跑过 sql/add_phone_login.sql；没跑就给出明确提示，而不是抛一堆 SQL 异常 */
    private boolean phoneSchemaReady() {
        if (phoneColumnReady == null) {
            try {
                Integer col = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.COLUMNS " +
                                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_user' AND COLUMN_NAME = 'phone'",
                        Integer.class);
                Integer tbl = jdbcTemplate.queryForObject(
                        "SELECT COUNT(*) FROM information_schema.TABLES " +
                                "WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_verify_code'",
                        Integer.class);
                phoneColumnReady = col != null && col > 0 && tbl != null && tbl > 0;
            } catch (Exception e) {
                phoneColumnReady = false;
            }
        }
        return phoneColumnReady;
    }

    private void requirePhoneSchema() {
        if (!phoneSchemaReady()) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "数据库还缺手机登录相关的表/字段，请先用 root 在 Navicat 里执行 sql/add_phone_login.sql");
        }
    }

    private static void checkPhone(String phone) {
        if (!phone.matches(PHONE_REGEX)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入正确的 11 位手机号");
        }
    }

    // ==================================================================
    //  发验证码
    // ==================================================================

    @PostMapping("/send-code")
    public Map<String, Object> sendCode(@RequestBody Map<String, String> body) {
        requirePhoneSchema();
        String phone = str(body, "phone");
        String scene = "register".equals(str(body, "scene")) ? "register" : "login";
        checkPhone(phone);

        Map<String, Object> data = verifyCodeService.send(phone, scene);
        String msg = smsService.isMock()
                ? "验证码已生成（模拟短信，直接看提示里的验证码）"
                : "验证码已发送，请查收短信";
        return reply(200, msg, data);
    }

    // ==================================================================
    //  手机号 + 验证码 登录
    // ==================================================================

    @PostMapping("/phone-login")
    public Map<String, Object> phoneLogin(@RequestBody Map<String, String> body) {
        requirePhoneSchema();
        String phone = str(body, "phone");
        String code = str(body, "code");
        checkPhone(phone);
        if (code.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入验证码");
        }

        verifyCodeService.verify(phone, code, "login");

        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT user_id, username, role FROM t_user WHERE phone = ?", phone);
        if (rows.isEmpty()) {
            return reply(404, "该手机号还没有注册，请先注册", null);
        }
        Map<String, Object> row = rows.get(0);
        return reply(200, "登录成功，欢迎 " + row.get("username"), loginData(row));
    }

    // ==================================================================
    //  手机号 + 验证码 注册
    // ==================================================================

    @PostMapping("/phone-register")
    public Map<String, Object> phoneRegister(@RequestBody Map<String, String> body) {
        requirePhoneSchema();
        String phone = str(body, "phone");
        String code = str(body, "code");
        String username = str(body, "username");
        String password = str(body, "password");

        checkPhone(phone);
        if (code.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请输入验证码");
        }
        if (username.length() < 2 || username.length() > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名长度需在 2-20 个字符之间");
        }
        if (password.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码至少 6 位");
        }

        // 先校验验证码（通过后这条码立刻作废，防止重复提交）
        verifyCodeService.verify(phone, code, "register");

        Integer phoneCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_user WHERE phone = ?", Integer.class, phone);
        if (phoneCnt != null && phoneCnt > 0) {
            return reply(400, "该手机号已注册，可以直接登录", null);
        }
        Integer nameCnt = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_user WHERE username = ?", Integer.class, username);
        if (nameCnt != null && nameCnt > 0) {
            return reply(400, "该用户名已被占用，换一个试试", null);
        }

        KeyHolder keyHolder = new GeneratedKeyHolder();
        String hash = passwordEncoder.encode(password);
        jdbcTemplate.update(con -> {
            // role / create_time 走表默认值
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO t_user (username, phone, password) VALUES (?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, username);
            ps.setString(2, phone);
            ps.setString(3, hash);
            return ps;
        }, keyHolder);

        Number key = keyHolder.getKey();
        return reply(200, "注册成功，已自动登录",
                loginData(key == null ? null : key.intValue(), username));
    }

    // ==================================================================
    //  账号密码登录（username 位置也允许填手机号）
    // ==================================================================

    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, String> body) {
        String account = str(body, "username");
        String password = body.get("password") == null ? "" : body.get("password");

        if (account.isEmpty() || password.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名和密码不能为空");
        }

        String sql = phoneSchemaReady()
                ? "SELECT user_id, username, password, role FROM t_user WHERE username = ? OR phone = ?"
                : "SELECT user_id, username, password, role FROM t_user WHERE username = ?";
        List<Map<String, Object>> rows = phoneSchemaReady()
                ? jdbcTemplate.queryForList(sql, account, account)
                : jdbcTemplate.queryForList(sql, account);

        if (rows.isEmpty()) {
            return reply(401, "用户名或密码错误", null);
        }
        Map<String, Object> row = rows.get(0);
        String stored = (String) row.get("password");
        if (stored == null || !passwordEncoder.matches(password, stored)) {
            return reply(401, "用户名或密码错误", null);
        }
        return reply(200, "登录成功，欢迎 " + row.get("username"), loginData(row));
    }

    // ==================================================================
    //  账号密码注册（不带手机号，保留原来的用法）
    // ==================================================================

    @PostMapping("/register")
    public Map<String, Object> register(@RequestBody Map<String, String> body) {
        String username = str(body, "username");
        String password = body.get("password") == null ? "" : body.get("password");

        if (username.isEmpty() || password.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名和密码不能为空");
        }
        if (username.length() < 2 || username.length() > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "用户名长度需在 2-20 个字符之间");
        }
        if (password.length() < 6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "密码至少 6 位");
        }

        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_user WHERE username = ?", Integer.class, username);
        if (exists != null && exists > 0) {
            return reply(400, "该用户名已被注册，请换一个", null);
        }

        KeyHolder keyHolder = new GeneratedKeyHolder();
        String hash = passwordEncoder.encode(password);
        jdbcTemplate.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO t_user (username, password) VALUES (?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, username);
            ps.setString(2, hash);
            return ps;
        }, keyHolder);

        Number key = keyHolder.getKey();
        return reply(200, "注册成功，已自动登录",
                loginData(key == null ? null : key.intValue(), username));
    }

    // ==================================================================
    //  校验令牌 / 退出登录
    // ==================================================================

    /** 前端启动时用它确认本地存的 token 还有效，顺便刷新用户名 */
    @GetMapping("/me")
    public Map<String, Object> me(HttpServletRequest request) {
        Integer userId = AuthContext.userId(request);
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT user_id, username, role FROM t_user WHERE user_id = ?", userId);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "账号不存在，请重新登录");
        }
        Map<String, Object> row = rows.get(0);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("userId", ((Number) row.get("user_id")).intValue());
        data.put("username", row.get("username"));
        data.put("role", row.get("role"));
        return reply(200, "已登录", data);
    }

    /** 退出登录：把当前 token 拉黑，别人再拿这个 token 也用不了了 */
    @PostMapping("/logout")
    public Map<String, Object> logout(HttpServletRequest request) {
        tokenService.revoke(request.getHeader("Authorization"));
        tokenService.revoke(request.getHeader("X-Auth-Token"));
        tokenService.revoke(request.getParameter("token"));
        return reply(200, "已退出登录", null);
    }
}
