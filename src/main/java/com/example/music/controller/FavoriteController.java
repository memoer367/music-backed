package com.example.music.controller;

import com.example.music.config.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 收藏相关接口。
 *
 * <p>安全改造：userId 不再由前端传，而是从登录 token 里解出来
 * （{@link AuthContext#userId(HttpServletRequest)}），别人改不了。</p>
 */
@RestController
@RequestMapping("/api/favorite")
@CrossOrigin // 允许前端跨域访问（本地演示用）
public class FavoriteController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 收藏一首歌
    @PostMapping("/add")
    public Map<String, Object> addFavorite(HttpServletRequest request,
                                           @RequestBody Map<String, Object> body) {
        int userId = AuthContext.userId(request);
        Integer songId = requireSong(body);

        // 快照字段（用户名/歌名/歌手名）显式写进去：
        // 云端数据库不建触发器也能填满，本地有触发器时结果一致，两边行为对得上。
        Map<String, Object> song = jdbcTemplate.queryForMap(
                "SELECT song_name, artist_name FROM t_song WHERE song_id = ?", songId);
        String username = jdbcTemplate.queryForObject(
                "SELECT username FROM t_user WHERE user_id = ?", String.class, userId);

        // INSERT IGNORE：重复收藏不会报错，靠 UNIQUE(user_id, song_id) 兜底
        int rows = jdbcTemplate.update(
                "INSERT IGNORE INTO t_favorite(user_id, username, song_id, song_name, artist_name, create_time) "
                        + "VALUES (?, ?, ?, ?, ?, NOW())",
                userId, username, songId,
                String.valueOf(song.get("song_name")),
                song.get("artist_name") == null ? "" : song.get("artist_name").toString());

        Map<String, Object> result = new LinkedHashMap<>();
        if (rows > 0) {
            result.put("code", 200);
            result.put("msg", "收藏成功！");
        } else {
            result.put("code", 201);
            result.put("msg", "这首歌已经收藏过了");
        }
        return result;
    }

    // 取消收藏
    @PostMapping("/remove")
    public Map<String, Object> removeFavorite(HttpServletRequest request,
                                              @RequestBody Map<String, Object> body) {
        int userId = AuthContext.userId(request);
        Integer songId = parseInt(body, "songId");

        int rows = jdbcTemplate.update(
                "DELETE FROM t_favorite WHERE user_id = ? AND song_id = ?", userId, songId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", 200);
        result.put("msg", rows > 0 ? "已取消收藏" : "没有这条收藏记录");
        return result;
    }

    /**
     * 查看「我的」收藏。
     * 路径从 /api/favorite/{userId} 改成 /api/favorite/mine：
     * 以前换个 userId 就能看别人的收藏，现在只能看自己的。
     */
    @GetMapping("/mine")
    public List<Map<String, Object>> getFavorites(HttpServletRequest request) {
        int userId = AuthContext.userId(request);
        String sql = "SELECT s.song_id AS songId, s.song_name AS songName, " +
                "s.artist_name AS artistName, s.audio_url AS audioUrl, s.cover_url AS coverUrl, " +
                "f.create_time AS favTime " +
                "FROM t_favorite f JOIN t_song s ON f.song_id = s.song_id " +
                "WHERE f.user_id = ? ORDER BY f.create_time DESC";
        return jdbcTemplate.queryForList(sql, userId);
    }

    // ============================== 校验 ==============================

    /** 取 songId 并确认这首歌真的存在（避免收藏表里出现指向不存在歌曲的脏记录） */
    private Integer requireSong(Map<String, Object> body) {
        Integer songId = parseInt(body, "songId");
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_song WHERE song_id = ?", Integer.class, songId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "没有这首歌");
        }
        return songId;
    }

    private Integer parseInt(Map<String, Object> body, String key) {
        Object value = body == null ? null : body.get(key);
        if (value == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, key + " 不能为空");
        }
        try {
            return Integer.valueOf(value.toString());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, key + " 必须是数字");
        }
    }
}
