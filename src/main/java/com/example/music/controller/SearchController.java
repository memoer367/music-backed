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
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 联网搜索：
 * 1) GET /api/search?keyword=xxx —— 后端依次尝试多个音乐搜索源，把歌名/歌手/专辑/播放地址返回给前端；
 * 2) POST /api/song/import      —— 把搜到的歌写入 t_song 表（按 audio_url 去重），返回数据库里的真实 song_id。
 * 入库之后再播放，播放记录 / 收藏 / 评论都能复用现有的接口。
 *
 * 为什么要有多个源：网易云公开搜索接口对海外机房 IP（Render 在新加坡）会返回空结果，
 * 而项目又部署在云端，所以就按「网易云直连 → 公共镜像 → iTunes」顺序兜底。
 */
@RestController
@RequestMapping("/api")
@CrossOrigin
public class SearchController {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private final JdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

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
        for (String source : new String[]{"netease", "vkeys", "gdstudio", "itunes"}) {
            try {
                List<Map<String, Object>> list = searchFrom(source, kw);
                System.out.println("[搜索] 源=" + source + " 关键词=" + kw + " 条数=" + list.size());
                if (!list.isEmpty()) {
                    result.put("code", 200);
                    result.put("source", source);
                    result.put("data", list);
                    return result;
                }
            } catch (Exception e) {
                System.out.println("[搜索] 源=" + source + " 失败：" + e);
            }
        }
        result.put("code", 200);
        result.put("source", "none");
        result.put("msg", "没有找到相关歌曲");
        result.put("data", new ArrayList<>());
        return result;
    }

    private List<Map<String, Object>> searchFrom(String source, String kw) throws Exception {
        return switch (source) {
            case "netease" -> fromNetease(kw);
            case "vkeys" -> fromVkeys(kw);
            case "gdstudio" -> fromGdstudio(kw);
            default -> fromItunes(kw);
        };
    }

    /** 源一：网易云官方公开搜索接口（国内网络/本地开发可用，海外机房可能返回空） */
    private List<Map<String, Object>> fromNetease(String kw) throws Exception {
        String url = "https://music.163.com/api/search/get?s="
                + URLEncoder.encode(kw, StandardCharsets.UTF_8) + "&type=1&offset=0&limit=20";
        JsonNode root = getJson(url, "https://music.163.com/");
        List<Map<String, Object>> list = new ArrayList<>();
        JsonNode songs = root.path("result").path("songs");
        if (songs.isArray()) {
            for (JsonNode s : songs) {
                long id = s.path("id").asLong();
                if (id <= 0) {
                    continue;
                }
                list.add(song(String.valueOf(id), s.path("name").asText(),
                        joinArtistNames(s.path("artists")), s.path("album").path("name").asText(),
                        s.path("duration").asLong() / 1000, outerUrl(id), "", false));
            }
        }
        return list;
    }

    /** 源二：公共镜像 api.vkeys.cn（返回网易云曲库，字段干净，海外可访问） */
    private List<Map<String, Object>> fromVkeys(String kw) throws Exception {
        String url = "https://api.vkeys.cn/v2/music/netease?word="
                + URLEncoder.encode(kw, StandardCharsets.UTF_8) + "&num=20";
        JsonNode root = getJson(url, null);
        List<Map<String, Object>> list = new ArrayList<>();
        JsonNode data = root.path("data");
        if (data.isArray()) {
            for (JsonNode s : data) {
                long id = s.path("id").asLong();
                if (id <= 0) {
                    continue;
                }
                String cover = s.path("cover").asText("");
                if (cover.startsWith("http://")) {
                    cover = "https://" + cover.substring("http://".length());
                }
                list.add(song(String.valueOf(id), s.path("song").asText(), s.path("singer").asText(),
                        s.path("album").asText(), 0, outerUrl(id), cover, false));
            }
        }
        return list;
    }

    /** 源三：公共镜像 music-api.gdstudio.xyz（同样是网易云曲库） */
    private List<Map<String, Object>> fromGdstudio(String kw) throws Exception {
        String url = "https://music-api.gdstudio.xyz/api.php?types=search&source=netease&name="
                + URLEncoder.encode(kw, StandardCharsets.UTF_8) + "&count=20";
        JsonNode root = getJson(url, null);
        List<Map<String, Object>> list = new ArrayList<>();
        if (root.isArray()) {
            for (JsonNode s : root) {
                String id = s.path("id").asText("");
                if (id.isEmpty() || !id.chars().allMatch(Character::isDigit)) {
                    continue;
                }
                String artists = "";
                JsonNode arr = s.path("artist");
                if (arr.isArray()) {
                    StringBuilder sb = new StringBuilder();
                    for (JsonNode a : arr) {
                        if (sb.length() > 0) {
                            sb.append("/");
                        }
                        sb.append(a.asText(""));
                    }
                    artists = sb.toString();
                }
                list.add(song(id, s.path("name").asText(), artists, s.path("album").asText(),
                        0, outerUrl(Long.parseLong(id)), "", false));
            }
        }
        return list;
    }

    /** 源四：Apple iTunes 公开搜索（全球可用、免 key，但只有 30 秒试听片段） */
    private List<Map<String, Object>> fromItunes(String kw) throws Exception {
        String url = "https://itunes.apple.com/search?term="
                + URLEncoder.encode(kw, StandardCharsets.UTF_8) + "&media=music&entity=song&limit=20&country=CN";
        JsonNode root = getJson(url, null);
        List<Map<String, Object>> list = new ArrayList<>();
        JsonNode results = root.path("results");
        if (results.isArray()) {
            for (JsonNode s : results) {
                String preview = s.path("previewUrl").asText("");
                String name = s.path("trackName").asText("");
                if (preview.isEmpty() || name.isEmpty()) {
                    continue;
                }
                String cover = s.path("artworkUrl100").asText("")
                        .replace("100x100", "600x600");
                Map<String, Object> item = song("itunes-" + s.path("trackId").asText(), name,
                        s.path("artistName").asText(), s.path("collectionName").asText(),
                        s.path("trackTimeMillis").asLong() / 1000, preview, cover, true);
                list.add(item);
            }
        }
        return list;
    }

    private Map<String, Object> song(String id, String name, String artist, String album,
                                     long duration, String audioUrl, String coverUrl, boolean preview) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("neteaseId", id);
        item.put("songName", name);
        item.put("artistName", artist);
        item.put("album", album);
        item.put("duration", duration);
        item.put("audioUrl", audioUrl);
        item.put("coverUrl", coverUrl);
        item.put("preview", preview);
        return item;
    }

    /** 网易云外链播放地址：浏览器（在国内）直接拉取，服务端不用转发 */
    private String outerUrl(long neteaseId) {
        return "https://music.163.com/song/media/outer/url?id=" + neteaseId + ".mp3";
    }

    private JsonNode getJson(String url, String referer) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(8))
                .header("User-Agent", UA)
                .header("Accept", "application/json, text/plain, */*")
                .GET();
        if (referer != null) {
            builder.header("Referer", referer);
        }
        HttpResponse<String> response = httpClient.send(builder.build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() >= 400) {
            throw new IllegalStateException("HTTP " + response.statusCode());
        }
        return objectMapper.readTree(response.body());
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
        Set<String> names = new LinkedHashSet<>();
        if (artists.isArray()) {
            for (JsonNode a : artists) {
                String name = a.path("name").asText("");
                if (!name.isEmpty()) {
                    names.add(name);
                }
            }
        }
        return String.join("/", names);
    }

    private String str(Map<String, Object> body, String key) {
        Object v = body == null ? null : body.get(key);
        return v == null ? "" : v.toString().trim();
    }
}
