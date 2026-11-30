package com.example.music.service;

import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * 统计口径的唯一维护者（数据一致性修复）。
 *
 * <p>改造前的问题：</p>
 * <ul>
 *     <li>{@code t_song.play_count} 在"记播放"里 +1、在"删播放记录"里<b>不回减</b> → 只会涨不会降，越用越偏；</li>
 *     <li>{@code t_song.comment_count} 靠数据库触发器维护，但那个触发器一次插评论<b>加 2</b>
 *         （实测：插 1 条评论，字段 +2），于是字段值和真实评论数长期对不上；</li>
 *     <li>{@code t_song_stat} 表里还有重复行、并且直接抄了上面那个错的值，没人读写，纯垃圾。</li>
 * </ul>
 *
 * <p>改造后统一一条规则：<b>计数字段不再"猜着加减"，而是写完源表之后重新数一遍</b>
 * （COUNT 出来的值写回去）。这样无论触发器有没有在旁边乱加，字段都能自愈。</p>
 *
 * <ul>
 *     <li>{@code t_song.play_count}    = 该歌在 t_play_history 里的记录数</li>
 *     <li>{@code t_song.comment_count} = 该歌在 t_comment 里的记录数</li>
 *     <li>{@code t_song_stat}          = 按 (stat_date, song_id) 从上面两张表聚合出来的纯派生数据，
 *                                       每次重建都先清空再算，不会有重复行</li>
 * </ul>
 *
 * <p>另外启动时 + 每 10 分钟做一次全量校准，用来收拾"以前用老代码/手工在 Navicat 里改出来"的脏数据。</p>
 */
@Service
public class StatService {

    private final JdbcTemplate jdbcTemplate;

    public StatService(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    // ==================================================================
    //  单首歌校准（写操作之后立刻调用，成本极低）
    // ==================================================================

    public void recomputeSong(Integer songId) {
        if (songId == null) {
            return;
        }
        try {
            jdbcTemplate.update(
                    "UPDATE t_song s SET "
                            + " s.play_count = (SELECT COUNT(*) FROM t_play_history h WHERE h.song_id = s.song_id), "
                            + " s.comment_count = (SELECT COUNT(*) FROM t_comment c WHERE c.song_id = s.song_id) "
                            + "WHERE s.song_id = ?", songId);
        } catch (Exception e) {
            System.out.println("[统计校准] 单首歌校准失败 songId=" + songId + "：" + e.getMessage());
        }
    }

    // ==================================================================
    //  全量校准
    // ==================================================================

    /** 按源表重算所有歌的播放/评论数，返回被更新的行数 */
    public int recomputeAll() {
        try {
            return jdbcTemplate.update(
                    "UPDATE t_song s SET "
                            + " s.play_count = (SELECT COUNT(*) FROM t_play_history h WHERE h.song_id = s.song_id), "
                            + " s.comment_count = (SELECT COUNT(*) FROM t_comment c WHERE c.song_id = s.song_id)");
        } catch (Exception e) {
            System.out.println("[统计校准] 全量校准失败：" + e.getMessage());
            return 0;
        }
    }

    /** 重建 t_song_stat（先清空再按天聚合），返回写入行数 */
    public int rebuildDailyStats() {
        try {
            jdbcTemplate.update("DELETE FROM t_song_stat");
            return jdbcTemplate.update(
                    "INSERT INTO t_song_stat(stat_date, song_id, play_count, comment_count) "
                            + "SELECT d.stat_date, d.song_id, "
                            + "  (SELECT COUNT(*) FROM t_play_history h "
                            + "     WHERE h.song_id = d.song_id AND DATE(h.play_time) = d.stat_date), "
                            + "  (SELECT COUNT(*) FROM t_comment c "
                            + "     WHERE c.song_id = d.song_id AND DATE(c.create_time) = d.stat_date) "
                            + "FROM (SELECT DISTINCT DATE(play_time) AS stat_date, song_id FROM t_play_history "
                            + "      UNION "
                            + "      SELECT DISTINCT DATE(create_time), song_id FROM t_comment) d "
                            + "ORDER BY d.stat_date, d.song_id");
        } catch (Exception e) {
            // 表可能被删了，或者统计表结构被改过：不影响主流程
            System.out.println("[统计校准] 重建 t_song_stat 失败：" + e.getMessage());
            return 0;
        }
    }

    // ==================================================================
    //  自动校准：启动时一次 + 定时一次
    // ==================================================================

    @EventListener(ApplicationReadyEvent.class)
    public void onStartup() {
        calibrate("启动");
    }

    @Scheduled(initialDelayString = "${app.stat.reconcile-ms:600000}",
            fixedDelayString = "${app.stat.reconcile-ms:600000}")
    public void onSchedule() {
        calibrate("定时");
    }

    private void calibrate(String reason) {
        int songs = recomputeAll();
        int statRows = rebuildDailyStats();
        System.out.println("[统计校准] " + reason + "校准完成：t_song 更新 " + songs
                + " 行，t_song_stat 重建 " + statRows + " 行");
    }
}
