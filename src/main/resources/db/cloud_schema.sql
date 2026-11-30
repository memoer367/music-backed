-- 云端建库：10 张表 + 4 个视图（由 sql/cloud_init.sql 自动切分生成，勿手改）
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS=0;

-- ============================================================
-- 云端初始化脚本（Aiven MySQL / 任意 MySQL 8 都能跑）
--
-- 用法：在云数据库的 SQL 控制台里，把本文件从头到尾执行一遍。
-- 内容：
--   1) 10 张表（含索引、外键、约束）
--   2) 4 个视图
--   3) 初始数据（3 个用户、8 首歌、1 个歌单、播放历史/收藏/评论等）
--
-- 说明：本地数据库里那套「触发器 + 存储过程」在这里故意不建。
--       应用层已经改成显式写快照字段（song_name / artist_name / username），
--       计数由后端每次写完后按源表 COUNT 重算，不再依赖触发器，
--       所以在任何 MySQL 8 上行为都一致。
-- ============================================================
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS=0;

DROP TABLE IF EXISTS `t_comment`;
CREATE TABLE `t_comment` (
  `comment_id` int NOT NULL AUTO_INCREMENT,
  `song_id` int DEFAULT NULL,
  `song_name` varchar(100) NOT NULL DEFAULT '',
  `user_id` int DEFAULT NULL,
  `username` varchar(50) NOT NULL DEFAULT '',
  `content` varchar(500) NOT NULL,
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  `artist_name` varchar(50) NOT NULL DEFAULT '',
  PRIMARY KEY (`comment_id`),
  KEY `idx_comment_song` (`song_id`),
  KEY `fk_comment_user` (`user_id`),
  KEY `idx_comment_song_time` (`song_id`,`create_time`),
  CONSTRAINT `fk_comment_song` FOREIGN KEY (`song_id`) REFERENCES `t_song` (`song_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_comment_user` FOREIGN KEY (`user_id`) REFERENCES `t_user` (`user_id`) ON DELETE CASCADE,
  CONSTRAINT `t_comment_ibfk_1` FOREIGN KEY (`song_id`) REFERENCES `t_song` (`song_id`) ON DELETE CASCADE,
  CONSTRAINT `t_comment_ibfk_2` FOREIGN KEY (`user_id`) REFERENCES `t_user` (`user_id`) ON DELETE CASCADE,
  CONSTRAINT `chk_comment_content` CHECK ((`content` <> _utf8mb4''))
) ENGINE=InnoDB AUTO_INCREMENT=11 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_download`;
CREATE TABLE `t_download` (
  `download_id` int NOT NULL AUTO_INCREMENT,
  `user_id` int NOT NULL,
  `song_id` int NOT NULL,
  `username` varchar(50) NOT NULL DEFAULT '',
  `song_name` varchar(100) NOT NULL DEFAULT '',
  `artist_name` varchar(50) NOT NULL DEFAULT '',
  `download_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`download_id`),
  KEY `idx_download_user` (`user_id`),
  KEY `idx_download_song` (`song_id`),
  KEY `idx_download_time` (`download_time`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='歌曲下载记录';
DROP TABLE IF EXISTS `t_favorite`;
CREATE TABLE `t_favorite` (
  `favorite_id` int NOT NULL AUTO_INCREMENT COMMENT '收藏ID',
  `user_id` int NOT NULL COMMENT '用户ID',
  `username` varchar(50) NOT NULL DEFAULT '',
  `song_id` int NOT NULL COMMENT '歌曲ID',
  `song_name` varchar(100) NOT NULL DEFAULT '',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '收藏时间',
  `artist_name` varchar(50) NOT NULL DEFAULT '',
  PRIMARY KEY (`favorite_id`),
  UNIQUE KEY `uk_fav_user_song` (`user_id`,`song_id`),
  KEY `fk_fav_song` (`song_id`),
  CONSTRAINT `fk_fav_song` FOREIGN KEY (`song_id`) REFERENCES `t_song` (`song_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_fav_user` FOREIGN KEY (`user_id`) REFERENCES `t_user` (`user_id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=7 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_play_history`;
CREATE TABLE `t_play_history` (
  `history_id` int NOT NULL AUTO_INCREMENT COMMENT '历史ID',
  `user_id` int NOT NULL COMMENT '用户ID',
  `username` varchar(50) NOT NULL DEFAULT '',
  `song_id` int NOT NULL COMMENT '歌曲ID',
  `song_name` varchar(100) NOT NULL DEFAULT '',
  `play_time` datetime DEFAULT CURRENT_TIMESTAMP COMMENT '播放时间',
  `artist_name` varchar(50) NOT NULL DEFAULT '',
  PRIMARY KEY (`history_id`),
  KEY `fk_hist_song` (`song_id`),
  KEY `idx_hist_user_time` (`user_id`,`play_time`),
  CONSTRAINT `fk_hist_song` FOREIGN KEY (`song_id`) REFERENCES `t_song` (`song_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_hist_user` FOREIGN KEY (`user_id`) REFERENCES `t_user` (`user_id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=21 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_playlist`;
CREATE TABLE `t_playlist` (
  `playlist_id` int NOT NULL AUTO_INCREMENT,
  `playlist_name` varchar(100) NOT NULL,
  `user_id` int NOT NULL,
  PRIMARY KEY (`playlist_id`),
  KEY `fk_playlist_user` (`user_id`),
  CONSTRAINT `fk_playlist_user` FOREIGN KEY (`user_id`) REFERENCES `t_user` (`user_id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_playlist_song`;
CREATE TABLE `t_playlist_song` (
  `id` int NOT NULL AUTO_INCREMENT,
  `playlist_id` int DEFAULT NULL,
  `song_id` int DEFAULT NULL,
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_playlist_song` (`playlist_id`,`song_id`),
  KEY `fk_ps_song` (`song_id`),
  CONSTRAINT `fk_ps_playlist` FOREIGN KEY (`playlist_id`) REFERENCES `t_playlist` (`playlist_id`) ON DELETE CASCADE,
  CONSTRAINT `fk_ps_song` FOREIGN KEY (`song_id`) REFERENCES `t_song` (`song_id`) ON DELETE CASCADE,
  CONSTRAINT `t_playlist_song_ibfk_1` FOREIGN KEY (`playlist_id`) REFERENCES `t_playlist` (`playlist_id`),
  CONSTRAINT `t_playlist_song_ibfk_2` FOREIGN KEY (`song_id`) REFERENCES `t_song` (`song_id`)
) ENGINE=InnoDB AUTO_INCREMENT=4 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_song`;
CREATE TABLE `t_song` (
  `song_id` int NOT NULL AUTO_INCREMENT,
  `song_name` varchar(100) NOT NULL,
  `artist_name` varchar(50) DEFAULT NULL,
  `audio_url` varchar(255) DEFAULT NULL COMMENT '音频文件路径',
  `cover_url` varchar(255) DEFAULT NULL COMMENT '封面图路径',
  `play_count` int NOT NULL DEFAULT '0',
  `comment_count` int DEFAULT '0',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`song_id`),
  KEY `idx_song_name` (`song_name`),
  CONSTRAINT `t_song_chk_1` CHECK ((`comment_count` >= 0))
) ENGINE=InnoDB AUTO_INCREMENT=12 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_song_stat`;
CREATE TABLE `t_song_stat` (
  `stat_id` int NOT NULL AUTO_INCREMENT,
  `stat_date` date DEFAULT NULL,
  `song_id` int DEFAULT NULL,
  `play_count` int DEFAULT NULL,
  `comment_count` int DEFAULT NULL,
  PRIMARY KEY (`stat_id`),
  KEY `fk_stat_song` (`song_id`),
  CONSTRAINT `fk_stat_song` FOREIGN KEY (`song_id`) REFERENCES `t_song` (`song_id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=268 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_user`;
CREATE TABLE `t_user` (
  `user_id` int NOT NULL AUTO_INCREMENT,
  `username` varchar(50) NOT NULL,
  `phone` varchar(20) DEFAULT NULL COMMENT '手机号',
  `password` varchar(100) NOT NULL,
  `role` varchar(20) DEFAULT 'USER',
  `create_time` datetime DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`user_id`),
  UNIQUE KEY `username` (`username`),
  UNIQUE KEY `uk_user_username` (`username`),
  UNIQUE KEY `uk_user_phone` (`phone`),
  CONSTRAINT `chk_user_role` CHECK ((`role` in (_utf8mb4'USER',_utf8mb4'ADMIN'))),
  CONSTRAINT `t_user_chk_1` CHECK ((`role` in (_utf8mb4'USER',_utf8mb4'ADMIN')))
) ENGINE=InnoDB AUTO_INCREMENT=10 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
DROP TABLE IF EXISTS `t_verify_code`;
CREATE TABLE `t_verify_code` (
  `id` bigint NOT NULL AUTO_INCREMENT,
  `phone` varchar(20) NOT NULL,
  `code` varchar(6) NOT NULL,
  `scene` varchar(20) NOT NULL COMMENT 'login=登录 register=注册',
  `expire_time` datetime NOT NULL,
  `used` tinyint NOT NULL DEFAULT '0',
  `fail_count` tinyint NOT NULL DEFAULT '0',
  `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (`id`),
  KEY `idx_phone_scene` (`phone`,`scene`)
) ENGINE=InnoDB AUTO_INCREMENT=2 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ============================================================
-- 视图（代码里用到 v_comment_detail / v_playlist_detail）
-- ============================================================
CREATE OR REPLACE VIEW v_comment_detail AS
SELECT c.comment_id, c.song_id, c.content, c.create_time, u.username
FROM t_comment c
LEFT JOIN t_user u ON u.user_id = c.user_id;

CREATE OR REPLACE VIEW v_playlist_detail AS
SELECT p.playlist_id, p.playlist_name, u.username AS creator_name,
       s.song_id, s.song_name, s.artist_name, s.audio_url, s.cover_url
FROM t_playlist p
JOIN t_user u ON u.user_id = p.user_id
JOIN t_playlist_song ps ON ps.playlist_id = p.playlist_id
JOIN t_song s ON s.song_id = ps.song_id;

CREATE OR REPLACE VIEW v_hot_songs AS
SELECT song_id, song_name, artist_name, comment_count
FROM t_song WHERE comment_count > 0
ORDER BY comment_count DESC;

CREATE OR REPLACE VIEW v_song_rank AS
SELECT song_id, song_name, artist_name, play_count, comment_count
FROM t_song ORDER BY play_count DESC, song_id;
-- ============================================================
-- 初始数据
-- ============================================================

SET FOREIGN_KEY_CHECKS=1;
