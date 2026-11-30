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
 * 1) GET  /api/search?keyword=xxx —— 依次尝试多个搜索源，返回歌名/歌手/专辑/可播放地址；
 * 2) GET  /api/song/resolve      —— 给缺播放地址的歌（只有曲库信息、没有音源）从 iTunes 补一个试听地址；
 * 3) POST /api/song/import       —— 把搜到的歌写入 t_song 表（按 audio_url 去重），返回真实 song_id。
 *
 * 为什么这么绕：网易云的公开搜索接口和免费外链音源（music.163.com/song/media/outer/url）
 * 现在对海外机房 IP 基本不可用（部署在 Render 新加坡），而且免费外链已经失效；
 * iTunes 的搜索 + 30 秒试听地址（audio-ssl.itunes.apple.com）是全球可用的合法音源，
 * 所以用它保证"搜得到也放得响"，纯曲库信息则用国内公共镜像兜底。
 */
@RestController
@RequestMapping("/api")
@CrossOrigin
public class SearchController {

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    /**
     * 繁体→简体对照（只收常用字，用于判断 iTunes 返回的结果跟用户搜的词有没有关系）。
     * iTunes 的搜索很"宽容"：搜一个不存在的词也会返回一堆不相干的歌，所以必须自己过滤。
     */
    private static final String[][] CN_PAIRS = {
            {"倫", "伦"}, {"傑", "杰"}, {"陳", "陈"}, {"張", "张"}, {"劉", "刘"}, {"黃", "黄"},
            {"楊", "杨"}, {"羅", "罗"}, {"葉", "叶"}, {"許", "许"}, {"鄭", "郑"}, {"謝", "谢"},
            {"鄧", "邓"}, {"鍾", "钟"}, {"譚", "谭"}, {"溫", "温"}, {"盧", "卢"}, {"蕭", "萧"},
            {"蘇", "苏"}, {"賴", "赖"}, {"嚴", "严"}, {"歐", "欧"}, {"馮", "冯"}, {"韓", "韩"},
            {"龍", "龙"}, {"鳳", "凤"}, {"萬", "万"}, {"齊", "齐"}, {"喬", "乔"}, {"顏", "颜"},
            {"顧", "顾"}, {"龔", "龚"}, {"龐", "庞"}, {"賈", "贾"}, {"費", "费"}, {"賀", "贺"},
            {"釋", "释"}, {"麗", "丽"}, {"瑋", "玮"}, {"潔", "洁"}, {"靜", "静"}, {"愛", "爱"},
            {"戀", "恋"}, {"夢", "梦"}, {"藍", "蓝"}, {"綠", "绿"}, {"紅", "红"}, {"嗎", "吗"},
            {"誰", "谁"}, {"讓", "让"}, {"經", "经"}, {"過", "过"}, {"還", "还"}, {"與", "与"},
            {"從", "从"}, {"為", "为"}, {"開", "开"}, {"關", "关"}, {"會", "会"}, {"麼", "么"},
            {"裡", "里"}, {"聲", "声"}, {"電", "电"}, {"線", "线"}, {"灣", "湾"}, {"點", "点"},
            {"無", "无"}, {"話", "话"}, {"語", "语"}, {"說", "说"}, {"請", "请"}, {"錯", "错"},
            {"邊", "边"}, {"遠", "远"}, {"進", "进"}, {"見", "见"}, {"場", "场"}, {"業", "业"},
            {"樣", "样"}, {"車", "车"}, {"東", "东"}, {"馬", "马"}, {"鳥", "鸟"}, {"魚", "鱼"},
            {"風", "风"}, {"雲", "云"}, {"頭", "头"}, {"頁", "页"}, {"題", "题"}, {"願", "愿"},
            {"類", "类"}, {"體", "体"}, {"驗", "验"}, {"驚", "惊"}, {"劇", "剧"}, {"認", "认"},
            {"識", "识"}, {"記", "记"}, {"談", "谈"}, {"論", "论"}, {"證", "证"}, {"據", "据"},
            {"變", "变"}, {"轉", "转"}, {"達", "达"}, {"運", "运"}, {"動", "动"}, {"結", "结"},
            {"樂", "乐"}, {"傷", "伤"}, {"堅", "坚"}, {"強", "强"}, {"離", "离"}, {"飛", "飞"},
            {"憶", "忆"}, {"讀", "读"}, {"寫", "写"}, {"聽", "听"}, {"誰", "谁"}
    };

    private static final Map<Character, Character> CN_MAP = buildCnMap();

    private static Map<Character, Character> buildCnMap() {
        Map<Character, Character> map = new LinkedHashMap<>();
        for (String[] pair : CN_PAIRS) {
            map.put(pair[0].charAt(0), pair[1].charAt(0));
        }
        return map;
    }

    /** iTunes 搜索用的商店：先中文区（歌名/歌手是中文），再美国区 */
    private static final String[] ITUNES_STORES = {"TW", "HK", "US"};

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
        // 顺序：能直接播放的源优先，只有曲库信息的源放后面兜底
        for (String source : new String[]{"itunes", "vkeys", "gdstudio", "netease"}) {
            try {
                List<Map<String, Object>> list = searchFrom(source, kw);
                System.out.println("[搜索] 源=" + source + " 关键词=" + kw + " 条数=" + list.size());
                if (!list.isEmpty()) {
                    result.put("code", 200);
                    result.put("source", source);
                    result.put("playable", !"vkeys".equals(source) && !"gdstudio".equals(source)
                            && !"netease".equals(source));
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
            case "itunes" -> fromItunes(kw);
            case "vkeys" -> fromVkeys(kw);
            case "gdstudio" -> fromGdstudio(kw);
            default -> fromNetease(kw);
        };
    }

    /** 源一：Apple iTunes 公开搜索（全球可用、免 key、自带 30 秒试听地址） */
    private List<Map<String, Object>> fromItunes(String kw) throws Exception {
        List<Map<String, Object>> list = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (String country : ITUNES_STORES) {
            String url = "https://itunes.apple.com/search?term=" + URLEncoder.encode(kw, StandardCharsets.UTF_8)
                    + "&media=music&entity=song&limit=20&country=" + country;
            JsonNode root = getJson(url, null);
            JsonNode results = root.path("results");
            if (!results.isArray()) {
                continue;
            }
            for (JsonNode s : results) {
                String preview = s.path("previewUrl").asText("");
                String name = s.path("trackName").asText("");
                String artist = s.path("artistName").asText("");
                if (preview.isEmpty() || name.isEmpty()) {
                    continue;
                }
                // iTunes 对不存在的词也会硬凑一堆结果，这里只留跟关键词沾边的
                if (!relevant(kw, name, artist)) {
                    continue;
                }
                String key = name + "|" + artist;
                if (!seen.add(key)) {
                    continue;
                }
                String cover = s.path("artworkUrl100").asText("").replace("100x100", "600x600");
                list.add(song("itunes:" + s.path("trackId").asText(), name, artist,
                        s.path("collectionName").asText(), s.path("trackTimeMillis").asLong() / 1000,
                        preview, cover, true));
            }
            if (list.size() >= 20) {
                break;
            }
        }
        return list.size() > 20 ? new ArrayList<>(list.subList(0, 20)) : list;
    }

    /** 源二：公共镜像 api.vkeys.cn（网易云曲库，信息全，但没有可直接播放的地址） */
    private List<Map<String, Object>> fromVkeys(String kw) throws Exception {
        String url = "https://api.vkeys.cn/v2/music/netease?word="
                + URLEncoder.encode(kw, StandardCharsets.UTF_8) + "&num=20";
        JsonNode root = getJson(url, null);
        List<Map<String, Object>> list = new ArrayList<>();
        JsonNode data = root.path("data");
        if (data.isArray()) {
            for (JsonNode s : data) {
                long id = s.path("id").asLong();
                String name = s.path("song").asText("");
                if (id <= 0 || name.isEmpty()) {
                    continue;
                }
                String cover = s.path("cover").asText("");
                if (cover.startsWith("http://")) {
                    cover = "https://" + cover.substring("http://".length());
                }
                list.add(song("netease:" + id, name, s.path("singer").asText(),
                        s.path("album").asText(), 0, "", cover, false));
            }
        }
        return list;
    }

    /** 源三：公共镜像 music-api.gdstudio.xyz（同样是网易云曲库，也没有音源地址） */
    private List<Map<String, Object>> fromGdstudio(String kw) throws Exception {
        String url = "https://music-api.gdstudio.xyz/api.php?types=search&source=netease&name="
                + URLEncoder.encode(kw, StandardCharsets.UTF_8) + "&count=20";
        JsonNode root = getJson(url, null);
        List<Map<String, Object>> list = new ArrayList<>();
        if (root.isArray()) {
            for (JsonNode s : root) {
                String id = s.path("id").asText("");
                String name = s.path("name").asText("");
                if (id.isEmpty() || name.isEmpty() || !id.chars().allMatch(Character::isDigit)) {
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
                list.add(song("netease:" + id, name, artists, s.path("album").asText(), 0, "", "", false));
            }
        }
        return list;
    }

    /** 源四：网易云官方公开搜索接口（国内本机可用，海外机房通常返回空） */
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
                list.add(song("netease:" + id, s.path("name").asText(),
                        joinArtistNames(s.path("artists")), s.path("album").path("name").asText(),
                        s.path("duration").asLong() / 1000, "", "", false));
            }
        }
        return list;
    }

    /**
     * 给没有播放地址的歌补一个音源：GET /api/song/resolve?name=七里香&artist=周杰伦
     * 实际做法是拿"歌名 + 歌手"再去 iTunes 搜一次，取第一条带试听地址的结果。
     */
    @GetMapping("/song/resolve")
    public Map<String, Object> resolve(@RequestParam(value = "name", required = false) String name,
                                       @RequestParam(value = "artist", required = false) String artist) {
        Map<String, Object> result = new LinkedHashMap<>();
        String songName = name == null ? "" : name.trim();
        String artistName = artist == null ? "" : artist.trim();
        if (songName.isEmpty()) {
            result.put("code", 400);
            result.put("msg", "name 不能为空");
            return result;
        }
        String kw = artistName.isEmpty() ? songName : songName + " " + artistName;
        try {
            JsonNode best = findItunesTrack(songName, artistName, kw);
            if (best == null) {
                result.put("code", 404);
                result.put("msg", "没有找到可播放的音源");
                return result;
            }
            result.put("code", 200);
            result.put("audioUrl", best.path("previewUrl").asText(""));
            result.put("coverUrl", best.path("artworkUrl100").asText("").replace("100x100", "600x600"));
            result.put("duration", best.path("trackTimeMillis").asLong() / 1000);
            result.put("songName", best.path("trackName").asText(""));
            result.put("artistName", best.path("artistName").asText(""));
            result.put("preview", true);
        } catch (Exception e) {
            result.put("code", 500);
            result.put("msg", "解析音源失败：" + e.getMessage());
        }
        return result;
    }

    private JsonNode findItunesTrack(String songName, String artistName, String kw) throws Exception {
        String wantName = normalize(songName);
        String wantArtist = normalize(artistName);
        for (String country : ITUNES_STORES) {
            String url = "https://itunes.apple.com/search?term=" + URLEncoder.encode(kw, StandardCharsets.UTF_8)
                    + "&media=music&entity=song&limit=10&country=" + country;
            JsonNode results = getJson(url, null).path("results");
            if (!results.isArray()) {
                continue;
            }
            JsonNode fallback = null;
            for (JsonNode s : results) {
                if (s.path("previewUrl").asText("").isEmpty()) {
                    continue;
                }
                String name = normalize(s.path("trackName").asText(""));
                String artist = normalize(s.path("artistName").asText(""));
                boolean nameHit = !name.isEmpty() && (name.contains(wantName) || wantName.contains(name));
                boolean artistHit = wantArtist.isEmpty() || (!artist.isEmpty()
                        && (artist.contains(wantArtist) || wantArtist.contains(artist)));
                if (nameHit && artistHit) {
                    return s;
                }
                if (nameHit && fallback == null) {
                    fallback = s;
                }
            }
            if (fallback != null) {
                return fallback;
            }
        }
        return null;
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
            result.put("msg", "这首歌没有可播放的音源");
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

    private String normalize(String s) {
        return s == null ? "" : s.replaceAll("[\\s\\u00a0]", "").toLowerCase();
    }

    /** 归一化：去空白 + 繁体转简体 + 小写，方便做"这个词跟结果有没有关系"的判断 */
    private String cn(String s) {
        if (s == null || s.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (Character.isWhitespace(c)) {
                continue;
            }
            Character mapped = CN_MAP.get(c);
            sb.append(mapped == null ? c : mapped);
        }
        return sb.toString().toLowerCase();
    }

    /**
     * 判断一条结果跟关键词是否沾边：
     * 歌名/歌手包含关键词、关键词包含歌名/歌手，或者有任意两个字的关键词片段出现在歌名/歌手里。
     */
    private boolean relevant(String keyword, String songName, String artistName) {
        String k = cn(keyword);
        String n = cn(songName);
        String a = cn(artistName);
        if (k.isEmpty()) {
            return true;
        }
        if ((!n.isEmpty() && (n.contains(k) || k.contains(n)))
                || (!a.isEmpty() && (a.contains(k) || (a.length() >= 2 && k.contains(a))))) {
            return true;
        }
        for (int i = 0; i + 1 < k.length(); i++) {
            String gram = k.substring(i, i + 2);
            if (n.contains(gram) || a.contains(gram)) {
                return true;
            }
        }
        return false;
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
