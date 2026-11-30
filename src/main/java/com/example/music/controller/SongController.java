package com.example.music.controller;

import com.example.music.entity.Song;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.BeanPropertyRowMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
@CrossOrigin // 允许前端跨域访问（本地演示用）
public class SongController {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    // 前端请求路径：http://localhost:8080/api/playlist/1
    @GetMapping("/playlist/{id}")
    public List<Song> getPlaylistSongs(@PathVariable Integer id) {
        String sql = "SELECT song_id AS songId, song_name AS songName, " +
                "artist_name AS artistName, audio_url AS audioUrl, cover_url AS coverUrl " +
                "FROM v_playlist_detail WHERE playlist_id = ?";
        return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(Song.class), id);
    }

    // 前端请求路径：http://localhost:8080/api/local-songs
    // 本地歌曲 = 内置的 static/music/ 下的歌（audio_url 以 /music/ 开头）
    //          + 页面里「导入音频」上传到 uploads/ 的歌（audio_url 以 /uploads/ 开头）
    @GetMapping("/local-songs")
    public List<Song> getLocalSongs() {
        String sql = "SELECT song_id AS songId, song_name AS songName, " +
                "artist_name AS artistName, audio_url AS audioUrl, cover_url AS coverUrl " +
                "FROM t_song WHERE audio_url LIKE '/music/%' OR audio_url LIKE '/uploads/%' " +
                "ORDER BY song_id";
        return jdbcTemplate.query(sql, new BeanPropertyRowMapper<>(Song.class));
    }
}