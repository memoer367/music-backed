package com.example.music.controller;

import com.example.music.config.AuthContext;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 本地音乐导入 / 下载 / 下载记录。
 *
 * 1) POST /api/upload                —— 上传一个或多个音频文件，文件存到项目下的 uploads/ 目录，
 *                                       同时往 t_song 插一条记录（audio_url = /uploads/xxx.mp3）。
 *                                       入库之后，播放记录 / 收藏 / 评论 / 歌词 全部复用现有接口。
 * 2) POST /api/song/{id}/rename      —— 改歌名/歌手（导入的歌名字常常不规范）
 * 3) GET  /api/download/{songId}     —— 下载：先往 t_download 记一条下载记录，再把文件给浏览器
 * 4) GET  /api/download/history/{uid}—— 我的下载记录（页面上的「⬇ 下载记录」页签）
 * 5) GET  /api/song/{id}/cover       —— 没封面时用歌名首字生成一个色块封面（前端用，可选）
 */
@RestController
@RequestMapping("/api")
@CrossOrigin
public class UploadController {

    /** 允许上传的音频后缀 */
    private static final Set<String> ALLOWED_EXT = new HashSet<>(Arrays.asList(
            "mp3", "wav", "flac", "ogg", "m4a", "aac", "opus", "wma", "ape"));

    private final JdbcTemplate jdbcTemplate;
    private final Path uploadDir;

    public UploadController(JdbcTemplate jdbcTemplate,
                            @Value("${app.upload.dir:uploads}") String dir) throws IOException {
        this.jdbcTemplate = jdbcTemplate;
        this.uploadDir = Paths.get(dir).toAbsolutePath().normalize();
        Files.createDirectories(uploadDir);
        System.out.println("[导入音乐] 上传目录 = " + uploadDir);
    }

    public Path getUploadDir() {
        return uploadDir;
    }

    // ============================== 1. 上传导入 ==============================
    @PostMapping("/upload")
    public Map<String, Object> upload(@RequestParam("files") MultipartFile[] files) {
        Map<String, Object> result = new LinkedHashMap<>();
        List<Map<String, Object>> imported = new ArrayList<>();
        List<String> errors = new ArrayList<>();

        if (files == null || files.length == 0) {
            result.put("code", 400);
            result.put("msg", "没有收到文件");
            return result;
        }

        int index = 0;
        for (MultipartFile file : files) {
            index++;
            if (file == null || file.isEmpty()) {
                continue;
            }
            String original = file.getOriginalFilename() == null ? "" : file.getOriginalFilename();
            String ext = extensionOf(original);
            if (!ALLOWED_EXT.contains(ext)) {
                errors.add(original + " —— 不是支持的音频格式（支持 mp3/wav/flac/ogg/m4a/aac/opus/wma/ape）");
                continue;
            }
            try {
                // 存盘：u<时间戳>_<序号>.<后缀>，用纯 ASCII 文件名，避免 URL 里有中文出问题
                String storedName = "u" + System.currentTimeMillis() + "_" + index + "." + ext;
                Path target = uploadDir.resolve(storedName).normalize();
                if (!target.startsWith(uploadDir)) {
                    errors.add(original + " —— 文件名非法");
                    continue;
                }
                try (InputStream in = file.getInputStream()) {
                    Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
                }

                String audioUrl = "/uploads/" + storedName;
                String baseName = baseNameOf(original);          // 去掉后缀
                String[] parsed = parseNameAndArtist(baseName);   // [歌名, 歌手]
                String songName = parsed[0];
                String artistName = parsed[1];

                Integer songId = insertSong(songName, artistName, audioUrl);

                Map<String, Object> item = new LinkedHashMap<>();
                item.put("songId", songId);
                item.put("songName", songName);
                item.put("artistName", artistName);
                item.put("audioUrl", audioUrl);
                item.put("fileName", original);
                item.put("size", file.getSize());
                imported.add(item);
            } catch (Exception e) {
                errors.add(original + " —— 导入失败：" + e.getMessage());
            }
        }

        result.put("code", imported.isEmpty() ? 500 : 200);
        result.put("data", imported);
        result.put("errors", errors);
        if (imported.isEmpty()) {
            result.put("msg", errors.isEmpty() ? "没有可导入的文件" : errors.get(0));
        } else {
            result.put("msg", "成功导入 " + imported.size() + " 首");
        }
        return result;
    }

    // ============================== 2. 改名 ==============================
    @PostMapping("/song/{songId}/rename")
    public Map<String, Object> rename(@PathVariable Integer songId, @RequestBody Map<String, Object> body) {
        Map<String, Object> result = new LinkedHashMap<>();
        String songName = str(body, "songName");
        String artistName = str(body, "artistName");
        if (songName.isEmpty()) {
            result.put("code", 400);
            result.put("msg", "歌名不能为空");
            return result;
        }
        // 只能改「自己导入的歌」（audio_url 以 /uploads/ 开头），
        // 内置歌单里的歌不给改，避免任何登录用户把系统歌名改乱
        List<Map<String, Object>> rows = jdbcTemplate.queryForList(
                "SELECT audio_url FROM t_song WHERE song_id = ?", songId);
        if (rows.isEmpty()) {
            result.put("code", 404);
            result.put("msg", "没有这首歌");
            return result;
        }
        String audioUrl = str(rows.get(0).get("audio_url"));
        if (!audioUrl.startsWith("/uploads/")) {
            result.put("code", 403);
            result.put("msg", "只能修改自己导入的歌曲");
            return result;
        }
        int updated = jdbcTemplate.update(
                "UPDATE t_song SET song_name = ?, artist_name = ? WHERE song_id = ?",
                songName, artistName, songId);
        if (updated > 0) {
            syncSnapshotNames(songId, songName, artistName);
        }
        result.put("code", updated > 0 ? 200 : 404);
        result.put("msg", updated > 0 ? "已修改" : "没有这首歌");
        return result;
    }

    /**
     * 歌名改了以后，播放历史 / 收藏 / 评论 / 下载记录里存的「歌名快照」一起改。
     *
     * <p>这几张表都冗余存了 song_name / artist_name（为了方便直接看表），
     * 如果只在 t_song 改名，别处还留着旧名字，就变成"同一个事实存了好几份、互相对不上"。</p>
     */
    private void syncSnapshotNames(Integer songId, String songName, String artistName) {
        String[] tables = {"t_play_history", "t_favorite", "t_comment", "t_download"};
        for (String table : tables) {
            try {
                jdbcTemplate.update(
                        "UPDATE " + table + " SET song_name = ?, artist_name = ? WHERE song_id = ?",
                        songName, artistName, songId);
            } catch (Exception e) {
                // t_download 可能还没建；单张表失败不影响改名本身
                System.out.println("[改名同步] 更新 " + table + " 快照失败：" + e.getMessage());
            }
        }
    }

    // ============================== 3. 下载 ==============================
    // 安全改造：userId 从 token 里取（下载记录记到谁头上由登录身份决定），
    // 前端用 <a> 直接点链接没法带请求头，所以支持 ?token=xxx（拦截器认这个参数）。
    @GetMapping("/download/{songId}")
    public ResponseEntity<?> download(HttpServletRequest request, @PathVariable Integer songId) {
        int userId = AuthContext.userId(request);
        // 1) 查歌曲
        List<Map<String, Object>> rows;
        try {
            rows = jdbcTemplate.queryForList(
                    "SELECT song_id, song_name, artist_name, audio_url FROM t_song WHERE song_id = ?", songId);
        } catch (Exception e) {
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "查询歌曲失败：" + e.getMessage());
        }
        if (rows.isEmpty()) {
            return error(HttpStatus.NOT_FOUND, "没有这首歌");
        }
        Map<String, Object> song = rows.get(0);
        String songName = str(song.get("song_name"));
        String artistName = str(song.get("artist_name"));
        String audioUrl = str(song.get("audio_url"));
        if (audioUrl.isEmpty()) {
            return error(HttpStatus.BAD_REQUEST, "这首歌没有音频地址，无法下载");
        }

        // 2) 记下载记录（表没建也不影响下载，只是不记录）
        recordDownload(userId, songId, songName, artistName);

        // 3) 外链歌曲（网易云等）：直接 302 让浏览器去下载
        if (audioUrl.startsWith("http://") || audioUrl.startsWith("https://")) {
            return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(audioUrl)).build();
        }

        // 4) 本地文件：/uploads/ 在项目目录下，/music/ 在 classpath 里
        try {
            Resource resource;
            if (audioUrl.startsWith("/uploads/")) {
                String name = audioUrl.substring("/uploads/".length());
                Path p = uploadDir.resolve(name).normalize();
                if (!p.startsWith(uploadDir) || !Files.exists(p)) {
                    return error(HttpStatus.NOT_FOUND, "音频文件不存在（可能被删了）");
                }
                resource = new FileSystemResource(p);
            } else {
                resource = new ClassPathResource("static" + audioUrl);
                if (!resource.exists()) {
                    return error(HttpStatus.NOT_FOUND, "音频文件不存在");
                }
            }

            String ext = extensionOf(audioUrl);
            String downloadName = buildDownloadName(songName, artistName, ext);

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_OCTET_STREAM);
            headers.set(HttpHeaders.CONTENT_DISPOSITION,
                    "attachment; filename=\"download." + (ext.isEmpty() ? "mp3" : ext) + "\"; filename*=UTF-8''"
                            + encode(downloadName));
            return new ResponseEntity<>(resource, headers, HttpStatus.OK);
        } catch (Exception e) {
            return error(HttpStatus.INTERNAL_SERVER_ERROR, "下载失败：" + e.getMessage());
        }
    }

    // ============================== 4. 下载记录 ==============================
    // 路径从 /api/download/history/{userId} 改成 /api/download/history：只能看自己的
    @GetMapping("/download/history")
    public Map<String, Object> downloadHistory(HttpServletRequest request) {
        int userId = AuthContext.userId(request);
        Map<String, Object> result = new LinkedHashMap<>();
        try {
            List<Map<String, Object>> list = jdbcTemplate.queryForList(
                    "SELECT d.download_id AS downloadId, d.song_id AS songId, " +
                            "d.song_name AS songName, d.artist_name AS artistName, " +
                            "s.audio_url AS audioUrl, s.cover_url AS coverUrl, " +
                            "d.download_time AS downloadTime " +
                            "FROM t_download d LEFT JOIN t_song s ON d.song_id = s.song_id " +
                            "WHERE d.user_id = ? ORDER BY d.download_time DESC, d.download_id DESC LIMIT 100",
                    userId);
            result.put("code", 200);
            result.put("data", list);
        } catch (Exception e) {
            // 最常见原因：还没执行 sql/add_download_table.sql
            result.put("code", 500);
            result.put("msg", "下载记录表 t_download 不存在，请先在 Navicat 里执行 sql/add_download_table.sql");
            result.put("data", new ArrayList<>());
        }
        return result;
    }

    // ============================== 内部工具 ==============================
    private Integer insertSong(String songName, String artistName, String audioUrl) {
        KeyHolder keyHolder = new GeneratedKeyHolder();
        jdbcTemplate.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(
                    "INSERT INTO t_song(song_name, artist_name, audio_url, cover_url, play_count, comment_count, create_time) "
                            + "VALUES (?, ?, ?, '', 0, 0, NOW())",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, songName);
            ps.setString(2, artistName);
            ps.setString(3, audioUrl);
            return ps;
        }, keyHolder);
        Number key = keyHolder.getKey();
        return key == null ? null : key.intValue();
    }

    /** 写下载记录；表不存在或其它异常都不影响下载本身 */
    private void recordDownload(Integer userId, Integer songId, String songName, String artistName) {
        if (userId == null) {
            return;
        }
        String username = "";
        try {
            List<String> names = jdbcTemplate.queryForList(
                    "SELECT username FROM t_user WHERE user_id = ?", String.class, userId);
            if (!names.isEmpty() && names.get(0) != null) {
                username = names.get(0);
            }
        } catch (Exception ignore) {
            // 忽略
        }
        try {
            jdbcTemplate.update(
                    "INSERT INTO t_download(user_id, song_id, username, song_name, artist_name, download_time) "
                            + "VALUES (?, ?, ?, ?, ?, NOW())",
                    userId, songId, username, songName, artistName);
        } catch (Exception e) {
            System.out.println("[下载记录] 写入失败（t_download 表可能还没建）：" + e.getMessage());
        }
    }

    /**
     * 从文件名猜歌名和歌手：
     * "周杰伦 - 七里香.mp3"      -> [七里香, 周杰伦]
     * "七里香 - 周杰伦.mp3"      -> [七里香, 周杰伦]（顺序猜不出来，按「第一个是歌手」处理）
     * "七里香.mp3"               -> [七里香, 未知歌手]
     */
    private String[] parseNameAndArtist(String baseName) {
        String name = baseName == null ? "" : baseName.trim();
        name = name.replace('_', ' ').replaceAll("\\s+", " ").trim();
        if (name.isEmpty()) {
            return new String[]{"未知歌曲", "未知歌手"};
        }
        String[] parts = name.split("\\s*[-–—]\\s*");
        if (parts.length >= 2) {
            String first = parts[0].trim();
            String second = parts[1].trim();
            if (!first.isEmpty() && !second.isEmpty()) {
                // 约定：文件名里前面是歌手，后面是歌名
                return new String[]{second, first};
            }
        }
        return new String[]{name, "未知歌手"};
    }

    private String baseNameOf(String fileName) {
        String name = fileName == null ? "" : fileName;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) {
            name = name.substring(slash + 1);
        }
        int dot = name.lastIndexOf('.');
        if (dot > 0) {
            name = name.substring(0, dot);
        }
        return name.trim();
    }

    private String extensionOf(String fileName) {
        if (fileName == null) {
            return "";
        }
        String clean = fileName;
        int q = clean.indexOf('?');
        if (q >= 0) {
            clean = clean.substring(0, q);
        }
        int dot = clean.lastIndexOf('.');
        if (dot < 0 || dot == clean.length() - 1) {
            return "";
        }
        return clean.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private String buildDownloadName(String songName, String artistName, String ext) {
        String name = songName == null ? "" : songName.trim();
        String artist = artistName == null ? "" : artistName.trim();
        StringBuilder sb = new StringBuilder();
        if (!name.isEmpty()) {
            sb.append(name);
        } else {
            sb.append("歌曲");
        }
        if (!artist.isEmpty() && !"未知歌手".equals(artist)) {
            sb.append(" - ").append(artist);
        }
        if (!ext.isEmpty()) {
            sb.append('.').append(ext);
        }
        return sb.toString().replaceAll("[\\\\/:*?\"<>|]", "_");
    }

    private String encode(String text) {
        return java.net.URLEncoder.encode(text, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private String str(Object value) {
        return value == null ? "" : value.toString().trim();
    }

    private String str(Map<String, Object> body, String key) {
        return body == null ? "" : str(body.get(key));
    }

    private ResponseEntity<Map<String, Object>> error(HttpStatus status, String msg) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", status.value());
        body.put("msg", msg);
        return ResponseEntity.status(status).body(body);
    }
}
