package com.example.music.controller;

import com.example.music.config.AuthContext;
import com.example.music.service.StatService;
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
 * 评论相关接口。
 *
 * <p>两处改造：</p>
 * <ol>
 *     <li><b>安全</b>：评论人 userId 从 token 里解出来，不能再冒充别人发评论；</li>
 *     <li><b>数据一致性</b>：往 t_comment 插一行之后，立刻按真实评论数把
 *         {@code t_song.comment_count} 重算一遍。
 *         原来的写法完全依赖数据库触发器，而那个触发器一次插评论会给计数 <b>加 2</b>
 *         （实测：插 1 条评论，字段 +2），所以字段长期偏大一倍。</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/comment")
@CrossOrigin // 允许前端跨域访问（本地演示用）
public class CommentController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StatService statService;

    // 获取某首歌的评论 —— 用视图 v_comment_detail（评论和用户名已 JOIN 好）
    @GetMapping("/{songId}")
    public List<Map<String, Object>> getComments(@PathVariable Integer songId) {
        String sql = "SELECT content, create_time, username " +
                "FROM v_comment_detail WHERE song_id = ? ORDER BY create_time DESC";
        return jdbcTemplate.queryForList(sql, songId);
    }

    // 发表评论 —— 走存储过程 sp_add_comment 写入（事务在过程内），随后重算评论数
    @PostMapping("/add")
    public Map<String, Object> addComment(HttpServletRequest request,
                                          @RequestBody Map<String, Object> body) {
        int userId = AuthContext.userId(request);

        // 参数校验：防止缺字段/非数字直接 500
        if (body == null || body.get("songId") == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "songId 不能为空");
        }
        Integer songId;
        try {
            songId = Integer.valueOf(body.get("songId").toString());
        } catch (NumberFormatException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "songId 必须是数字");
        }
        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_song WHERE song_id = ?", Integer.class, songId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "没有这首歌");
        }

        String content = body.get("content") == null ? "" : body.get("content").toString().trim();
        if (content.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "评论内容不能为空");
        }
        if (content.length() > 500) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "评论内容过长（最多 500 字）");
        }

        // 直接 INSERT，不再调用存储过程、也不依赖触发器：
        // 歌名/歌手名/用户名这些"快照字段"先在 Java 里查出来，再随评论一起写进去。
        // 这样做有两个好处：
        //   1) 云端数据库只要建了表就能用，不需要额外建存储过程/触发器；
        //   2) 本地数据库里那个"插一条评论给计数加 2"的触发器，也不会和
        //      INSERT…SELECT t_song 这种写法打架（实测会报 ERROR 1442）。
        Map<String, Object> song = null;
        try {
            song = jdbcTemplate.queryForMap(
                    "SELECT song_name, artist_name FROM t_song WHERE song_id = ?", songId);
        } catch (Exception ignored) {
            // 查不到就走下面的 404
        }
        if (song == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "没有这首歌");
        }
        String songName = song.get("song_name") == null ? "" : song.get("song_name").toString();
        String artistName = song.get("artist_name") == null ? "" : song.get("artist_name").toString();
        String username = jdbcTemplate.queryForObject(
                "SELECT username FROM t_user WHERE user_id = ?", String.class, userId);

        jdbcTemplate.update(
                "INSERT INTO t_comment(song_id, song_name, artist_name, user_id, username, content, create_time) "
                        + "VALUES (?, ?, ?, ?, ?, ?, NOW())",
                songId, songName, artistName, userId, username, content);
        // 评论区真正的"事实"是 t_comment 的行数，写完之后以它为准
        statService.recomputeSong(songId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", 200);
        result.put("msg", "评论成功！");
        return result;
    }
}
