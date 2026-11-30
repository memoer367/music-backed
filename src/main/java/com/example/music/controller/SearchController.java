package com.example.music.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 联网搜索：
 * 1) GET /api/search?keyword=xxx  —— 后端代理网易云公开搜索接口，把歌名/歌手/专辑/播放地址返回给前端；
 * 2) POST /api/song/import       —— 把搜到的歌写入 t_song（按 audio_url 去重），返回数据库里的真实 song_id。
 * 入库之后再播放，播放记录 / 收藏 / 评论都能复用现有的接口。
 */
@RestController
@RequestMapping("/api")
@CrossOrigin
public class SearchController {

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newHttpClient();

    public SearchController(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    /** 联网搜索歌曲：GET /api/search?keyword=七里香 */
    @GetMapping("/search")
    public Map<String, Object> search(@RequestParam(value = "keyword", required = false) String keyword) {
        Map<String, Object> result = new LinkedHashMap<>();
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) {
            result.put("code", 200);
            result.put("data", new ArrayList<>());
            return result;
        }
        try {
            String url = "https://music.163.com/api/search/get?s="
                    + URLEncoder.encode(kw, StandardCharsets.UTF_8)
                    + "&type=1&offset=0&limit=20";
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .header("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36")
                    .header("Referer", "https://music.163.com/")
                    .GET()
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));

            JsonNode root = objectMapper.readTree(response.body());
            JsonNode songs = root.path("result").path("songs");

            List<Map<String, Object>> list = new ArrayList<>();
            if (songs.isArray()) {
                for (JsonNode s : songs) {
                    long neteaseId = s.path("id").asLong();
                    if (neteaseId <= 0) {
                        continue;
                    }
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("neteaseId", neteaseId);
                    item.put("songName", s.path("name").asText());
                    item.put("artistName", joinArtistNames(s.path("artists")));
                    item.put("album", s.path("album").path("name").asText());
                    item.put("duration", s.path("duration").asLong() / 1000); // 毫秒 -> 秒
                    item.put("fee", s.path("fee").asInt());                  // 0免费 / 1VIP / 8会员高音质
                    // 网易云外链播放地址（免费歌曲可用；VIP/版权受限歌曲会 302 到 404）
                    item.put("audioUrl", "https://music.163.com/song/media/outer/url?id=" + neteaseId + ".mp3");
                    item.put("coverUrl", "");
                    list.add(item);
                }
            }
            result.put("code", 200);
            result.put("data", list);
        } catch (Exception e) {
            result.put("code", 500);
            result.put("msg", "联网搜索失败：" + e.getMessage());
            result.put("data", new ArrayList<>());
        }
        return result;
    }

    /**
     * 把联网搜到的歌写入 t_song 表（按 audio_url 去重），返回数据库里的真实 song_id。
     * 这样播放记录 / 收藏 / 评论都能用现有的接口。
     */
    @PostMapping("/song/import")
    public Map<String, Object> importSong(@RequestBody Map<String, Object> body) {
        Map<String, Object> result = new LinkedHashMap<>();
        String songName = str(body, "songName");
        String artistName = str(body, "artistName");
        String audioUrl = str(body, "audioUrl");
        String coverUrl = str(body, "coverUrl");

        if (audioUrl.isEmpty()) {
            result.put("code", 400);
            result.put("msg", "audioUrl 不能为空");
            return result;
        }
        try {
            List<Integer> ids = jdbcTemplate.queryForList(
                    "SELECT song_id FROM t_song WHERE audio_url = ? LIMIT 1", Integer.class, audioUrl);
            Integer songId;
            if (!ids.isEmpty()) {
                songId = ids.get(0);
            } else {
                String finalName = songName.isEmpty() ? "未知歌曲" : songName;
                KeyHolder keyHolder = new GeneratedKeyHolder();
                jdbcTemplate.update(connection -> {
                    PreparedStatement ps = connection.prepareStatement(
                            "INSERT INTO t_song(song_name, artist_name, audio_url, cover_url, play_count, comment_count, create_time) "
                                    + "VALUES (?, ?, ?, ?, 0, 0, NOW())",
                            Statement.RETURN_GENERATED_KEYS);
                    ps.setString(1, finalName);
                    ps.setString(2, artistName);
                    ps.setString(3, audioUrl);
                    ps.setString(4, coverUrl);
                    return ps;
                }, keyHolder);
                Number key = keyHolder.getKey();
                songId = key == null ? null : key.intValue();
            }
            result.put("code", 200);
            result.put("songId", songId);
        } catch (Exception e) {
            result.put("code", 500);
            result.put("msg", "歌曲入库失败：" + e.getMessage());
        }
        return result;
    }

    private String joinArtistNames(JsonNode artists) {
        StringBuilder sb = new StringBuilder();
        if (artists.isArray()) {
            for (JsonNode a : artists) {
                String name = a.path("name").asText("");
                if (name.isEmpty()) {
                    continue;
                }
                if (sb.length() > 0) {
                    sb.append("/");
                }
                sb.append(name);
            }
        }
        return sb.toString();
    }

    private String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? "" : v.toString().trim();
    }
}
