package com.example.music.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.web.bind.annotation.*;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 歌词接口：GET /api/lyric?name=七里香&artist=周杰伦
 * <p>
 * 做法：先用「歌名 + 歌手」在网易云公开搜索接口里找最匹配的一首，再取它的 LRC 歌词原文，
 * 原样返回给前端，由前端解析成 [{time, text}] 并做高亮 / 点击跳转。
 * <p>
 * 结果放在内存缓存里（最多 300 条），同一首歌不会反复请求外网；数据库没有建表依赖。
 */
@RestController
@RequestMapping("/api")
@CrossOrigin
public class LyricsController {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final int CACHE_MAX = 300;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(8))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build();

    /** key = 歌名|歌手（小写） -> LRC 原文；只缓存非空的歌词 */
    private final Map<String, String> cache = new ConcurrentHashMap<>();

    /**
     * 取歌词。三种用法：
     * 1) /api/lyric?name=七里香&artist=周杰伦
     * 2) /api/lyric?neteaseId=186016          （已知道网易云 id 时最快）
     * 3) /api/lyric?name=七里香                （只有歌名也能搜）
     */
    @GetMapping("/lyric")
    public Map<String, Object> lyric(@RequestParam(value = "name", required = false) String name,
                                     @RequestParam(value = "artist", required = false) String artist,
                                     @RequestParam(value = "neteaseId", required = false) Long neteaseId) {
        Map<String, Object> result = new LinkedHashMap<>();
        String songName = name == null ? "" : name.trim();
        String artistName = artist == null ? "" : artist.trim();

        String cacheKey = (songName + "|" + artistName).toLowerCase();
        if (neteaseId == null && cache.containsKey(cacheKey)) {
            result.put("code", 200);
            result.put("msg", "ok(缓存)");
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("lrc", cache.get(cacheKey));
            data.put("songName", songName);
            data.put("artistName", artistName);
            data.put("neteaseId", null);
            result.put("data", data);
            return result;
        }

        if (neteaseId == null && songName.isEmpty()) {
            result.put("code", 400);
            result.put("msg", "name 不能为空");
            return result;
        }

        try {
            // 1) 没给 id 就先搜一首最匹配的
            String matchedName = songName;
            String matchedArtist = artistName;
            long id;
            String lrc;
            if (neteaseId != null && neteaseId > 0) {
                id = neteaseId;
                lrc = fetchLrc(id);
                if (lrc == null || lrc.trim().isEmpty()) {
                    result.put("code", 404);
                    result.put("msg", "这首歌暂时没有歌词");
                    return result;
                }
            } else {
                String keyword = (songName + " " + artistName).trim();
                JsonNode songs = searchSongs(keyword);
                if (songs == null || !songs.isArray() || songs.size() == 0) {
                    result.put("code", 404);
                    result.put("msg", "没有搜到这首歌的歌词");
                    return result;
                }
                // 按匹配度排序，然后从最匹配的开始试，取第一个真的有歌词的版本
                // （搜索里经常混着翻唱/MV 版，有的版本没传歌词）
                List<JsonNode> candidates = orderCandidates(songs, songName, artistName);
                if (candidates.isEmpty()) {
                    result.put("code", 404);
                    result.put("msg", "没有找到匹配的歌词");
                    return result;
                }
                long[] foundId = {0};
                String[] foundLrc = {null};
                String[] foundName = {songName};
                String[] foundArtist = {artistName};
                for (JsonNode s : candidates) {
                    long cid = s.path("id").asLong();
                    if (cid <= 0) {
                        continue;
                    }
                    String text = fetchLrc(cid);
                    if (text != null && !text.trim().isEmpty()) {
                        foundId[0] = cid;
                        foundLrc[0] = text;
                        foundName[0] = s.path("name").asText(songName);
                        foundArtist[0] = joinArtistNames(s.path("artists"));
                        break;
                    }
                }
                if (foundLrc[0] == null) {
                    result.put("code", 404);
                    result.put("msg", "这首歌暂时没有歌词");
                    return result;
                }
                id = foundId[0];
                lrc = foundLrc[0];
                matchedName = foundName[0];
                matchedArtist = foundArtist[0];
            }

            putCache(cacheKey, lrc);
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("lrc", lrc);
            data.put("neteaseId", id);
            data.put("songName", matchedName);
            data.put("artistName", matchedArtist);
            result.put("code", 200);
            result.put("msg", "ok");
            result.put("data", data);
        } catch (Exception e) {
            result.put("code", 500);
            result.put("msg", "获取歌词失败：" + e.getMessage());
        }
        return result;
    }

    // ---------------------------------------------------------------- 内部工具

    private void putCache(String key, String lrc) {
        if (cache.size() >= CACHE_MAX) {
            cache.clear();     // 简单粗暴：满了就清空，避免无限涨
        }
        cache.put(key, lrc);
    }

    private JsonNode searchSongs(String keyword) throws Exception {
        String url = "https://music.163.com/api/search/get?s="
                + URLEncoder.encode(keyword, StandardCharsets.UTF_8)
                + "&type=1&offset=0&limit=10";
        JsonNode root = objectMapper.readTree(get(url));
        return root.path("result").path("songs");
    }

    /**
     * 按匹配度给搜索结果排序：歌名完全相同 +100，歌名包含 +40，歌手对得上 +30，越靠前分越高。
     * 只取前 5 条去试歌词，避免一次请求打太多次外网。
     */
    private List<JsonNode> orderCandidates(JsonNode songs, String songName, String artistName) {
        List<JsonNode> list = new ArrayList<>();
        if (songs == null || !songs.isArray()) {
            return list;
        }
        String wantName = normalize(songName);
        String wantArtist = normalize(artistName);

        List<Object[]> scored = new ArrayList<>();   // {score, index, node}
        int index = 0;
        for (JsonNode s : songs) {
            String n = normalize(s.path("name").asText(""));
            String a = normalize(joinArtistNames(s.path("artists")));
            int score = 0;
            if (!wantName.isEmpty() && n.equals(wantName)) {
                score += 100;
            } else if (!wantName.isEmpty() && (n.contains(wantName) || wantName.contains(n))) {
                score += 40;
            }
            if (!wantArtist.isEmpty() && !a.isEmpty()
                    && (a.contains(wantArtist) || wantArtist.contains(a))) {
                score += 30;
            }
            score -= index;                          // 同分时保留搜索原顺序
            scored.add(new Object[]{score, s});
            index++;
        }
        scored.sort((x, y) -> Integer.compare((Integer) y[0], (Integer) x[0]));
        for (Object[] row : scored) {
            if (list.size() >= 5) {
                break;
            }
            // 分数低于 40 说明歌名跟要查的根本不像（纯靠搜索联想出来的），宁可不给歌词也不要给错的
            if ((Integer) row[0] < 40) {
                continue;
            }
            list.add((JsonNode) row[1]);
        }
        return list;
    }

    private String fetchLrc(long id) throws Exception {
        String url = "https://music.163.com/api/song/lyric?id=" + id + "&lv=-1&kv=-1&tv=-1";
        JsonNode root = objectMapper.readTree(get(url));
        JsonNode lrc = root.path("lrc").path("lyric");
        return lrc.isMissingNode() ? null : lrc.asText("");
    }

    private String get(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", UA)
                .header("Referer", "https://music.163.com/")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return response.body() == null ? "" : response.body();
    }

    private String normalize(String s) {
        return s == null ? "" : s.toLowerCase()
                .replace(" ", "")
                .replace("　", "")
                .replace("(", "（").replace(")", "）")
                .trim();
    }

    private String joinArtistNames(JsonNode artists) {
        StringBuilder sb = new StringBuilder();
        if (artists != null && artists.isArray()) {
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
}
