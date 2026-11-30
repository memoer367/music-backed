-- =====================================================================
-- optional_cleanup.sql  —— 数据层"同一个事实存好几份"的收尾清理（可选）
-- =====================================================================
-- 背景：
--   1) 应用层已经改成"每次写完都按源表重算计数"，所以就算触发器/过程还有毛病、
--      就算某个计数被谁手工改错，程序自己会在 10 分钟内、以及每次启动时重新校准回来。
--   2) 播放历史 / 收藏 / 评论 / 下载记录里冗余存的 song_name、artist_name、username，
--      只用于"直接看表方便"，页面显示一律走 JOIN 取最新名字；歌改名时后端会级联刷新这些快照列。
--   ⇒ 因此本文件的语句全部是**可选清理**，不执行也不影响任何功能。
--
-- 【必须用 root 执行】music_app 账号只有 SELECT/INSERT/UPDATE/DELETE/EXECUTE 权限，
--   没有 ALTER / CREATE / DROP / TRIGGER 权限，跑不了下面这些。
--   执行方式：Navicat 里用 root 连 music_db，逐条跑（不要一次性全选跑，看清楚每条在干什么）。
-- =====================================================================


-- ---------------------------------------------------------------------
-- 1) t_user 上有两个唯一约束：列定义里的 UNIQUE 和显式索引 uk_user_username
--    两者约束同一列，属于重复；留一个就够（性能上多维护一份索引）。
-- ---------------------------------------------------------------------
SHOW INDEX FROM t_user;          -- 先看一眼，确认 uk_user_username 存在
-- ALTER TABLE t_user DROP INDEX uk_user_username;


-- ---------------------------------------------------------------------
-- 2) 死对象：代码里没有任何一处调用（已用 grep 确认）
--    - sp_create_playlist / sp_create_user：早期建表脚本遗留
--    - fn_get_comment_count / func_get_comment_count：两个同名作用的函数，还重复
--    - v_hot_songs / v_song_rank：没有任何接口读这两个视图
--    ⚠ 千万别删：sp_add_comment（发评论在用）、v_comment_detail（查评论在用）、
--              v_playlist_detail（查歌单在用）
-- ---------------------------------------------------------------------
-- DROP PROCEDURE  IF EXISTS sp_create_playlist;
-- DROP PROCEDURE  IF EXISTS sp_create_user;
-- DROP FUNCTION   IF EXISTS fn_get_comment_count;
-- DROP FUNCTION   IF EXISTS func_get_comment_count;
-- DROP VIEW       IF EXISTS v_hot_songs;
-- DROP VIEW       IF EXISTS v_song_rank;


-- ---------------------------------------------------------------------
-- 3) t_comment 上的触发器：每插入 1 条评论，comment_count 被加了 2（已实测确认）
--    现在不影响结果：CommentController 写完立刻按 COUNT(*) 重算。
--    想从根上修好的话，按下面步骤做（可选）：
-- ---------------------------------------------------------------------
-- 3.1 先看现在挂了哪些触发器、叫什么名字（这一步只能用 root 看）：
-- SHOW TRIGGERS FROM music_db;
--
-- 3.2 把 Event Object Table = t_comment、Timing = BEFORE、Event = INSERT 的那几个
--     名字填进下面的 DROP（触发器名是我推测的，请以 SHOW TRIGGERS 结果为准）：
-- DROP TRIGGER IF EXISTS trg_comment_fill;
-- DROP TRIGGER IF EXISTS trg_comment_insert;
-- DROP TRIGGER IF EXISTS trg_after_comment_insert;
--
-- 3.3 重建一个干净版，只负责"把用户名 / 歌名快照填好"，绝不碰 t_song 的计数：
--
-- DELIMITER $$
-- CREATE TRIGGER trg_comment_fill BEFORE INSERT ON t_comment
-- FOR EACH ROW
-- BEGIN
--     IF NEW.username IS NULL OR NEW.username = '' THEN
--         SET NEW.username = IFNULL((SELECT username FROM t_user WHERE user_id = NEW.user_id), '');
--     END IF;
--     IF NEW.song_name IS NULL OR NEW.song_name = '' THEN
--         SET NEW.song_name = IFNULL((SELECT song_name FROM t_song WHERE song_id = NEW.song_id), '');
--     END IF;
--     IF NEW.artist_name IS NULL OR NEW.artist_name = '' THEN
--         SET NEW.artist_name = IFNULL((SELECT artist_name FROM t_song WHERE song_id = NEW.song_id), '');
--     END IF;
-- END$$
-- DELIMITER ;
--
-- 3.4 t_play_history、t_favorite 上同样有"填快照"的触发器，逻辑正确、不需要动。
--     （实测：直接用 SQL 往这两张表插数据，username/song_name/artist_name 会被自动填好。）


-- ---------------------------------------------------------------------
-- 4) t_song_stat：按天聚合的派生表，代码里没有任何接口读它，
--    只由 StatService 定时（10 分钟）从 t_play_history / t_comment 重建。
--    它的历史垃圾数据（重复日期行、抄错的 comment_count）已经在本次修复里清干净了，
--    不需要再动；如果你觉得它没用，可以直接删表，程序只会打印一行"重建失败"日志，不影响功能：
-- ---------------------------------------------------------------------
-- DROP TABLE IF EXISTS t_song_stat;


-- =====================================================================
-- 全部执行完没有副作用；一条都不执行也不会出问题。
-- =====================================================================
