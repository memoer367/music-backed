/* =====================================================================
   让「播放记录 / 收藏 / 评论」三张表里直接看到歌名、歌手、用户名
   —— 而不是只有 user_id / song_id 这种数字外键

   用法：Navicat 里用 root 连接 music_db，整段粘贴执行（只跑一次）
   说明：music_app 账号只有增删改查权限，没有 ALTER / TRIGGER，
         所以这个脚本必须用 root 跑（Navicat 默认一般就是 root）。

   跑完之后后端代码一行都不用改：现有 SQL 都是显式列名，
   多出来的列不影响查询；新插入的记录由触发器自动补歌名。
   ===================================================================== */


/* ---------------------------------------------------------------------
   1) 播放记录表 t_play_history
   --------------------------------------------------------------------- */
ALTER TABLE t_play_history
  ADD COLUMN username    VARCHAR(50)  NOT NULL DEFAULT '' AFTER user_id,
  ADD COLUMN song_name   VARCHAR(100) NOT NULL DEFAULT '' AFTER song_id,
  ADD COLUMN artist_name VARCHAR(50)  NOT NULL DEFAULT '';

/* 把历史记录里已有的歌名补上 */
UPDATE t_play_history h
  JOIN t_song s ON h.song_id = s.song_id
  JOIN t_user u ON h.user_id = u.user_id
SET h.username    = u.username,
    h.song_name   = s.song_name,
    h.artist_name = IFNULL(s.artist_name, '');

/* 以后每次插入播放记录，自动填歌名/歌手/用户名 */
DROP TRIGGER IF EXISTS trg_history_fill;
CREATE TRIGGER trg_history_fill BEFORE INSERT ON t_play_history
FOR EACH ROW
SET NEW.username    = IFNULL((SELECT username    FROM t_user WHERE user_id = NEW.user_id), ''),
    NEW.song_name   = IFNULL((SELECT song_name   FROM t_song WHERE song_id = NEW.song_id), ''),
    NEW.artist_name = IFNULL((SELECT artist_name FROM t_song WHERE song_id = NEW.song_id), '');


/* ---------------------------------------------------------------------
   2) 收藏表 t_favorite
   --------------------------------------------------------------------- */
ALTER TABLE t_favorite
  ADD COLUMN username    VARCHAR(50)  NOT NULL DEFAULT '' AFTER user_id,
  ADD COLUMN song_name   VARCHAR(100) NOT NULL DEFAULT '' AFTER song_id,
  ADD COLUMN artist_name VARCHAR(50)  NOT NULL DEFAULT '';

UPDATE t_favorite f
  JOIN t_song s ON f.song_id = s.song_id
  JOIN t_user u ON f.user_id = u.user_id
SET f.username    = u.username,
    f.song_name   = s.song_name,
    f.artist_name = IFNULL(s.artist_name, '');

DROP TRIGGER IF EXISTS trg_favorite_fill;
CREATE TRIGGER trg_favorite_fill BEFORE INSERT ON t_favorite
FOR EACH ROW
SET NEW.username    = IFNULL((SELECT username    FROM t_user WHERE user_id = NEW.user_id), ''),
    NEW.song_name   = IFNULL((SELECT song_name   FROM t_song WHERE song_id = NEW.song_id), ''),
    NEW.artist_name = IFNULL((SELECT artist_name FROM t_song WHERE song_id = NEW.song_id), '');


/* ---------------------------------------------------------------------
   3) 评论表 t_comment
   --------------------------------------------------------------------- */
ALTER TABLE t_comment
  ADD COLUMN username    VARCHAR(50)  NOT NULL DEFAULT '' AFTER user_id,
  ADD COLUMN song_name   VARCHAR(100) NOT NULL DEFAULT '' AFTER song_id,
  ADD COLUMN artist_name VARCHAR(50)  NOT NULL DEFAULT '';

UPDATE t_comment c
  JOIN t_song s ON c.song_id = s.song_id
  JOIN t_user u ON c.user_id = u.user_id
SET c.username    = u.username,
    c.song_name   = s.song_name,
    c.artist_name = IFNULL(s.artist_name, '');

DROP TRIGGER IF EXISTS trg_comment_fill;
CREATE TRIGGER trg_comment_fill BEFORE INSERT ON t_comment
FOR EACH ROW
SET NEW.username    = IFNULL((SELECT username    FROM t_user WHERE user_id = NEW.user_id), ''),
    NEW.song_name   = IFNULL((SELECT song_name   FROM t_song WHERE song_id = NEW.song_id), ''),
    NEW.artist_name = IFNULL((SELECT artist_name FROM t_song WHERE song_id = NEW.song_id), '');


/* ---------------------------------------------------------------------
   4) 检查效果
   --------------------------------------------------------------------- */
SELECT history_id, username, song_id, song_name, artist_name, play_time
FROM t_play_history ORDER BY play_time DESC LIMIT 10;

SELECT favorite_id, username, song_id, song_name, artist_name, create_time
FROM t_favorite ORDER BY create_time DESC LIMIT 10;
