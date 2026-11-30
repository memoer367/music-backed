package com.example.music.controller;

import com.example.music.config.AuthContext;
import com.example.music.service.StatService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 播放历史相关接口。
 *
 * <p>两处改造：</p>
 * <ol>
 *     <li><b>安全</b>：userId 从 token 里解出来，不再信任前端传的值；</li>
 *     <li><b>数据一致性</b>：播放次数不再手写 {@code play_count + 1}
 *         （以前"删播放记录"时没有对应的 -1，数字只涨不跌，越用越偏），
 *         改成写完历史表之后由 {@link StatService} 按真实行数重新数一遍。</li>
 * </ol>
 */
@RestController
@RequestMapping("/api/history")
@CrossOrigin // 允许前端跨域访问（本地演示用）
public class PlayHistoryController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StatService statService;

    // 记录一次播放：写历史 → 重算该歌播放次数
    @PostMapping("/add")
    public Map<String, Object> addHistory(HttpServletRequest request,
                                          @RequestBody Map<String, Object> body) {
        int userId = AuthContext.userId(request);
        Integer songId = parseInt(body, "songId");

        Integer exists = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM t_song WHERE song_id = ?", Integer.class, songId);
        if (exists == null || exists == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "没有这首歌");
        }

        // 1. 插入播放历史：快照字段（用户名/歌名/歌手名）显式写入，
        //    这样云端数据库即使不建触发器也能填满，和本地行为一致
        Map<String, Object> song = jdbcTemplate.queryForMap(
                "SELECT song_name, artist_name FROM t_song WHERE song_id = ?", songId);
        String username = jdbcTemplate.queryForObject(
                "SELECT username FROM t_user WHERE user_id = ?", String.class, userId);
        jdbcTemplate.update(
                "INSERT INTO t_play_history(user_id, username, song_id, song_name, artist_name, play_time) "
                        + "VALUES (?, ?, ?, ?, ?, NOW())",
                userId, username, songId,
                String.valueOf(song.get("song_name")),
                song.get("artist_name") == null ? "" : song.get("artist_name").toString());
        // 2. 播放次数 = 该歌的历史记录条数（唯一口径，不会再漂）
        statService.recomputeSong(songId);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", 200);
        result.put("msg", "已记录播放历史");
        return result;
    }

    // 删除一条播放记录（历史界面点"删除"）
    @PostMapping("/remove")
    public Map<String, Object> removeHistory(HttpServletRequest request,
                                             @RequestBody Map<String, Object> body) {
        int userId = AuthContext.userId(request);

        int rows;
        List<Integer> affectedSongs = new ArrayList<>();

        // 优先按主键 history_id 删（列表接口已返回 historyId）
        Object historyIdObj = body.get("historyId");
        if (historyIdObj != null && !historyIdObj.toString().trim().isEmpty()) {
            int historyId = Integer.parseInt(historyIdObj.toString());
            // 先记下这条记录是哪首歌，删完要重算它的播放次数
            affectedSongs.addAll(jdbcTemplate.queryForList(
                    "SELECT song_id FROM t_play_history WHERE history_id = ? AND user_id = ?",
                    Integer.class, historyId, userId));
            rows = jdbcTemplate.update(
                    "DELETE FROM t_play_history WHERE history_id = ? AND user_id = ?",
                    historyId, userId);
        } else {
            Integer songId = parseInt(body, "songId");
            Object playTimeObj = body.get("playTime");
            affectedSongs.add(songId);
            if (playTimeObj != null && !playTimeObj.toString().trim().isEmpty()) {
                // 兜底：按 song_id + play_time 删（正常情况下不会走到这里）
                rows = jdbcTemplate.update(
                        "DELETE FROM t_play_history WHERE user_id = ? AND song_id = ? AND play_time = ?",
                        userId, songId, playTimeObj.toString());
            } else {
                rows = jdbcTemplate.update(
                        "DELETE FROM t_play_history WHERE user_id = ? AND song_id = ?",
                        userId, songId);
            }
        }

        // 删完重算，播放次数跟着降下来（改造前这里什么都不做，数字永远是涨的）
        if (rows > 0) {
            for (Integer songId : affectedSongs) {
                statService.recomputeSong(songId);
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("code", 200);
        result.put("msg", rows > 0 ? "已删除播放记录" : "没有找到这条播放记录");
        return result;
    }

    /**
     * 查看「我的」播放历史（最近 50 条）。
     * 路径从 /api/history/{userId} 改成 /api/history/mine，只能看自己的。
     */
    @GetMapping("/mine")
    public List<Map<String, Object>> getHistory(HttpServletRequest request) {
        int userId = AuthContext.userId(request);
        String sql = "SELECT h.history_id AS historyId, " +
                "s.song_id AS songId, s.song_name AS songName, " +
                "s.artist_name AS artistName, s.audio_url AS audioUrl, s.cover_url AS coverUrl, " +
                "h.play_time AS playTime " +
                "FROM t_play_history h JOIN t_song s ON h.song_id = s.song_id " +
                "WHERE h.user_id = ? ORDER BY h.play_time DESC LIMIT 50";
        return jdbcTemplate.queryForList(sql, userId);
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
