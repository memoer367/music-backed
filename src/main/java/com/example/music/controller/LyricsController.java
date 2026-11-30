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
 * 歌词来源有两套，按环境变量 {@code LYRIC_MODE} 选：
 * <ul>
 *   <li>{@code auto}（默认，本机开发用）：先网易云（中文歌匹配度最好），拿不到再 LRCLIB</li>
 *   <li>{@code lrclib}（部署在海外服务器时用）：只用 LRCLIB。网易云搜索接口对海外 IP 会直接
 *       返回空结果，云端部署后歌词一直显示"没有搜到这首歌的歌词"就是这个原因。</li>
 *   <li>{@code netease}：只用网易云</li>
 * </ul>
 * LRCLIB（https://lrclib.net）是公开的全球歌词库，返回带时间轴的 LRC（syncedLyrics），
 * 拿不到同步歌词时会把纯文本歌词按歌曲时长平均分配时间轴兜底。
 * <p>
 * 结果放在内存缓存里（最多 300 条），同一首歌不会反复请求外网；数据库没有建表依赖。
 */
@RestController
@RequestMapping("/api")
@CrossOrigin
public class LyricsController {

    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static final String LRCLIB_API = "https://lrclib.net/api";
    private static final int CACHE_MAX = 300;

    /** auto | lrclib | netease */
    private final String sourceMode = System.getenv().getOrDefault("LYRIC_MODE", "auto")
            .trim().toLowerCase();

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
            result.put("data", payload(cache.get(cacheKey), songName, artistName, null, "cache"));
            return result;
        }

        if (neteaseId == null && songName.isEmpty()) {
            result.put("code", 400);
            result.put("msg", "name 不能为空");
            return result;
        }

        LyricHit hit = null;
        String reason = null;

        // 1) 网易云（国内 IP 命中率最高）
        if (!"lrclib".equals(sourceMode)) {
            try {
                hit = fromNetease(neteaseId, songName, artistName);
            } catch (Exception e) {
                reason = "网易云请求异常：" + e.getMessage();
            }
        }

        // 2) 网易云没结果（或本来就用 lrclib 模式）→ LRCLIB
        if (hit == null && !"netease".equals(sourceMode) && !songName.isEmpty()) {
            try {
                hit = fromLrclib(songName, artistName);
            } catch (Exception e) {
                reason = (reason == null ? "" : reason + "；") + "LRCLIB 请求异常：" + e.getMessage();
            }
        }

        if (hit == null) {
            result.put("code", 404);
            result.put("msg", "没有搜到这首歌的歌词" + (reason == null ? "" : "（" + reason + "）"));
            return result;
        }

        putCache(cacheKey, hit.lrc);
        result.put("code", 200);
        result.put("msg", "ok");
        result.put("data", payload(hit.lrc, hit.songName, hit.artistName, hit.neteaseId, hit.source));
        return result;
    }

    private Map<String, Object> payload(String lrc, String songName, String artistName,
                                        Long neteaseId, String source) {
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("lrc", lrc);
        data.put("neteaseId", neteaseId);
        data.put("songName", songName);
        data.put("artistName", artistName);
        data.put("source", source);
        return data;
    }

    // ---------------------------------------------------------------- 网易云

    /** 网易云：有 id 直接取歌词，没有就先搜索再逐个试。找不到返回 null（不抛业务异常）。 */
    private LyricHit fromNetease(Long neteaseId, String songName, String artistName) throws Exception {
        if (neteaseId != null && neteaseId > 0) {
            String lrc = fetchNeteaseLrc(neteaseId);
            if (lrc == null || lrc.trim().isEmpty()) {
                return null;
            }
            return new LyricHit(songName, artistName, lrc, neteaseId, "netease");
        }

        String keyword = (songName + " " + artistName).trim();
        JsonNode songs = searchNeteaseSongs(keyword);
        if (songs == null || !songs.isArray() || songs.size() == 0) {
            return null;
        }
        List<JsonNode> candidates = orderCandidates(songs, songName, artistName);
        for (JsonNode s : candidates) {
            long cid = s.path("id").asLong();
            if (cid <= 0) {
                continue;
            }
            String text = fetchNeteaseLrc(cid);
            if (text != null && !text.trim().isEmpty()) {
                return new LyricHit(s.path("name").asText(songName),
                        joinArtistNames(s.path("artists")), text, cid, "netease");
            }
        }
        return null;
    }

    private JsonNode searchNeteaseSongs(String keyword) throws Exception {
        String url = "https://music.163.com/api/search/get?s="
                + URLEncoder.encode(keyword, StandardCharsets.UTF_8)
                + "&type=1&offset=0&limit=10";
        JsonNode root = objectMapper.readTree(get(url));
        return root.path("result").path("songs");
    }

    private String fetchNeteaseLrc(long id) throws Exception {
        String url = "https://music.163.com/api/song/lyric?id=" + id + "&lv=-1&kv=-1&tv=-1";
        JsonNode root = objectMapper.readTree(get(url));
        JsonNode lrc = root.path("lrc").path("lyric");
        return lrc.isMissingNode() ? null : lrc.asText("");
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

        List<Object[]> scored = new ArrayList<>();   // {score, node}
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

    // ---------------------------------------------------------------- LRCLIB

    private LyricHit fromLrclib(String songName, String artistName) throws Exception {
        // 1) 按歌名搜索，再在结果里挑「歌手对得上 + 简体优先」的那一版
        LyricHit hit = lrclibSearch(songName, artistName);
        if (hit != null) {
            return hit;
        }
        // 2) 精确查询兜底（LRCLIB 的 /get 是专辑级精确匹配）
        return lrclibGet(songName, artistName);
    }

    private LyricHit lrclibGet(String songName, String artistName) throws Exception {
        StringBuilder url = new StringBuilder(LRCLIB_API).append("/get?track_name=").append(enc(songName));
        if (!artistName.isEmpty()) {
            url.append("&artist_name=").append(enc(artistName));
        }
        JsonNode root = getJsonOrNull(url.toString());
        if (root == null || root.isArray()) {
            return null;
        }
        return toLyricHit(root, songName, artistName);
    }

    /**
     * 按歌名搜索，再从结果里挑最合适的一版：
     * 歌名必须完全一致（避免"当你"配到"当我"），然后歌手对得上优先、简体优先。
     * LRCLIB 同一首歌常有多个版本（原唱/翻唱、繁体/简体），这里负责挑出体验最好的那条。
     */
    private LyricHit lrclibSearch(String songName, String artistName) throws Exception {
        String url = LRCLIB_API + "/search?track_name=" + enc(songName);
        JsonNode arr = getJsonOrNull(url);
        if (arr == null || !arr.isArray() || arr.size() == 0) {
            System.out.println("[歌词] LRCLIB 搜索无结果：" + songName + " / " + artistName);
            return null;
        }
        String wantName = normalize(songName);
        String wantArtist = artistKey(artistName);

        LyricHit best = null;
        int bestScore = Integer.MIN_VALUE;
        for (JsonNode it : arr) {
            if (!normalize(it.path("trackName").asText("")).equals(wantName)) {
                continue;
            }
            String lrc = pickLrc(it);
            if (lrc == null) {
                continue;
            }
            String itemArtist = artistKey(it.path("artistName").asText(""));
            boolean synced = it.hasNonNull("syncedLyrics")
                    && !it.path("syncedLyrics").asText("").trim().isEmpty();
            int score = 0;
            // 歌手对得上是第一优先级：宁可繁体，也不能张冠李戴
            if (!itemArtist.isEmpty() && !wantArtist.isEmpty()
                    && (itemArtist.contains(wantArtist) || wantArtist.contains(itemArtist))) {
                score += 200;
            }
            // 简体优先：LRCLIB 里同一首歌常同时有繁体版和简体版，大陆用户看简体更顺
            int trad = tradCount(lrc);
            if (trad <= 2) {
                score += 100;
            } else if (trad > 20) {
                score -= 100;
            }
            if (synced) {
                score += 5;
            }
            if (score > bestScore) {
                bestScore = score;
                best = new LyricHit(it.path("trackName").asText(songName),
                        it.path("artistName").asText(artistName), lrc, null, "lrclib");
            }
        }
        return best;
    }

    private LyricHit toLyricHit(JsonNode node, String songName, String artistName) {
        String lrc = pickLrc(node);
        if (lrc == null) {
            return null;
        }
        return new LyricHit(node.path("trackName").asText(songName),
                node.path("artistName").asText(artistName), lrc, null, "lrclib");
    }

    /** 优先同步歌词；只有纯文本时按歌曲时长平均铺一条时间轴兜底。 */
    private String pickLrc(JsonNode node) {
        if (node == null) {
            return null;
        }
        String synced = node.path("syncedLyrics").asText("");
        if (!synced.trim().isEmpty()) {
            return synced;
        }
        String plain = node.path("plainLyrics").asText("");
        if (plain.trim().isEmpty()) {
            return null;
        }
        double duration = node.path("duration").asDouble(0);
        return synthLrc(plain, duration);
    }

    /** 把纯文本歌词按时间平均分配成 LRC，保证前端"高亮 + 点击跳转"的解析逻辑照样能用。 */
    private String synthLrc(String plain, double duration) {
        List<String> lines = new ArrayList<>();
        for (String line : plain.split("\r?\n")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.startsWith("[")) {
                lines.add(t);
            }
        }
        if (lines.isEmpty()) {
            return null;
        }
        double total = duration > 20 ? duration : lines.size() * 4.0;
        double step = total / lines.size();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            double t = step * i;
            sb.append(String.format("[%02d:%05.2f]", (int) (t / 60), t % 60)).append(lines.get(i)).append('\n');
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- 内部工具

    private void putCache(String key, String lrc) {
        if (cache.size() >= CACHE_MAX) {
            cache.clear();     // 简单粗暴：满了就清空，避免无限涨
        }
        cache.put(key, lrc);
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

    /** 4xx 直接当"没有"返回 null，不抛异常（LRCLIB 查不到歌时就是 404 + 一小段 JSON）。 */
    private JsonNode getJsonOrNull(String url) throws Exception {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(12))
                .header("User-Agent", UA + " music-app/1.0")
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() >= 400) {
            return null;
        }
        String body = response.body();
        if (body == null || body.trim().isEmpty()) {
            return null;
        }
        return objectMapper.readTree(body);
    }

    private String enc(String s) {
        return URLEncoder.encode(s == null ? "" : s, StandardCharsets.UTF_8);
    }

    private String normalize(String s) {
        return s == null ? "" : s.toLowerCase()
                .replace(" ", "")
                .replace("　", "")
                .replace("(", "（").replace(")", "）")
                .trim();
    }

    /** 歌手名里常见的繁体字（用来把「周杰倫」和「周杰伦」当成同一个人） */
    private static final String ARTIST_TRAD = "倫傑陳張劉黃楊羅葉許鄭謝鄧鍾譚溫盧蕭蘇賴嚴歐馮韓龍鳳萬齊喬顏顧龔龐賈費賀釋麗瑋潔靜";
    private static final String ARTIST_SIMP = "伦杰陈张刘黄杨罗叶许郑谢邓钟谭温卢萧苏赖严欧冯韩龙凤万齐乔颜顾龚庞贾费贺释丽玮洁静";

    /** 歌手名归一化：去空格 + 繁体转简体，便于判断两条记录是不是同一个歌手 */
    private String artistKey(String s) {
        String n = normalize(s);
        if (n.isEmpty()) {
            return n;
        }
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            int p = ARTIST_TRAD.indexOf(c);
            sb.append(p >= 0 ? ARTIST_SIMP.charAt(p) : c);
        }
        return sb.toString();
    }

    /** 歌词里常见的繁体字（只放"只有繁体才会出现的字"，避免简体误判） */
    private static final String TRAD_CHARS = "們這時對個來為開關學電線灣點聲會裡麼愛戀憶夢誰讓經過還與從發現實處無話語說請謝錯邊遠進見場業樣種車東馬鳥魚龍風雲頭頁題顏願類體驗驚劇認識記許談論證據變轉達運動結束緣寫給聽讀書畫圖館網絡腦軟該於卻曾尋丟擁親淚溫暖陽陰離飛翔翅膀靜鬧獨寂寞幸傷樂痛堅強脆懼絕待隨屬繫妳嗎沒嗎";

    /** 数一段歌词里有多少个繁体字，用来在多个版本里挑简体版 */
    private int tradCount(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        int n = 0;
        for (int i = 0; i < s.length(); i++) {
            if (TRAD_CHARS.indexOf(s.charAt(i)) >= 0) {
                n++;
            }
        }
        return n;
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

    /** 一次歌词检索的结果 */
    private static final class LyricHit {
        final String songName;
        final String artistName;
        final String lrc;
        final Long neteaseId;
        final String source;

        LyricHit(String songName, String artistName, String lrc, Long neteaseId, String source) {
            this.songName = songName;
            this.artistName = artistName;
            this.lrc = lrc;
            this.neteaseId = neteaseId;
            this.source = source;
        }
    }
}
