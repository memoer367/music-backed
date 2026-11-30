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

/*!40101 SET @OLD_CHARACTER_SET_CLIENT=@@CHARACTER_SET_CLIENT */;
/*!40101 SET @OLD_CHARACTER_SET_RESULTS=@@CHARACTER_SET_RESULTS */;
/*!40101 SET @OLD_COLLATION_CONNECTION=@@COLLATION_CONNECTION */;
/*!50503 SET NAMES utf8mb4 */;
/*!40103 SET @OLD_TIME_ZONE=@@TIME_ZONE */;
/*!40103 SET TIME_ZONE='+00:00' */;
/*!40014 SET @OLD_UNIQUE_CHECKS=@@UNIQUE_CHECKS, UNIQUE_CHECKS=0 */;
/*!40014 SET @OLD_FOREIGN_KEY_CHECKS=@@FOREIGN_KEY_CHECKS, FOREIGN_KEY_CHECKS=0 */;
/*!40101 SET @OLD_SQL_MODE=@@SQL_MODE, SQL_MODE='NO_AUTO_VALUE_ON_ZERO' */;
/*!40111 SET @OLD_SQL_NOTES=@@SQL_NOTES, SQL_NOTES=0 */;
DROP TABLE IF EXISTS `t_comment`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_download`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_favorite`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_play_history`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_playlist`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
CREATE TABLE `t_playlist` (
  `playlist_id` int NOT NULL AUTO_INCREMENT,
  `playlist_name` varchar(100) NOT NULL,
  `user_id` int NOT NULL,
  PRIMARY KEY (`playlist_id`),
  KEY `fk_playlist_user` (`user_id`),
  CONSTRAINT `fk_playlist_user` FOREIGN KEY (`user_id`) REFERENCES `t_user` (`user_id`) ON DELETE CASCADE
) ENGINE=InnoDB AUTO_INCREMENT=3 DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_playlist_song`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_song`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_song_stat`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_user`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;
DROP TABLE IF EXISTS `t_verify_code`;
/*!40101 SET @saved_cs_client     = @@character_set_client */;
/*!50503 SET character_set_client = utf8mb4 */;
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
/*!40101 SET character_set_client = @saved_cs_client */;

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
INSERT INTO `t_comment` VALUES (1,1,'七里香',1,'admin','你好','2026-11-24 16:29:52','周杰伦');
INSERT INTO `t_comment` VALUES (2,1,'七里香',1,'admin','Good','2026-11-24 16:40:33','周杰伦');
INSERT INTO `t_comment` VALUES (4,1,'七里香',1,'admin','hello','2026-11-24 16:59:53','周杰伦');
INSERT INTO `t_comment` VALUES (5,1,'七里香',1,'admin','1','2026-11-24 17:26:27','周杰伦');
INSERT INTO `t_comment` VALUES (6,6,'Love Love Love (live)',1,'admin','1','2026-11-30 17:23:59','刘耀文');
INSERT INTO `t_download` VALUES (1,6,1,'sectest_auto','七里香','周杰伦','2026-11-30 18:13:12');
INSERT INTO `t_favorite` VALUES (3,1,'admin',1,'七里香','2026-11-30 10:08:49','周杰伦');
INSERT INTO `t_favorite` VALUES (4,1,'admin',3,'当你','2026-11-30 10:56:37','林俊杰');
INSERT INTO `t_favorite` VALUES (5,1,'admin',6,'Love Love Love (live)','2026-11-30 16:59:52','刘耀文');
INSERT INTO `t_play_history` VALUES (1,1,'admin',1,'七里香','2026-11-24 18:45:20','周杰伦');
INSERT INTO `t_play_history` VALUES (2,1,'admin',1,'七里香','2026-11-30 09:54:46','周杰伦');
INSERT INTO `t_play_history` VALUES (3,1,'admin',2,'江南','2026-11-30 10:08:32','林俊杰');
INSERT INTO `t_play_history` VALUES (4,1,'admin',1,'七里香','2026-11-30 10:08:33','周杰伦');
INSERT INTO `t_play_history` VALUES (5,1,'admin',1,'七里香','2026-11-30 10:56:08','周杰伦');
INSERT INTO `t_play_history` VALUES (6,1,'admin',3,'当你','2026-11-30 10:56:12','林俊杰');
INSERT INTO `t_play_history` VALUES (7,1,'admin',4,'Love Story','2026-11-30 16:59:15','Taylor Swift');
INSERT INTO `t_play_history` VALUES (8,1,'admin',5,'Love','2026-11-30 16:59:19','Keyshia Cole');
INSERT INTO `t_play_history` VALUES (9,1,'admin',6,'Love Love Love (live)','2026-11-30 16:59:21','刘耀文');
INSERT INTO `t_play_history` VALUES (10,1,'admin',7,'小情歌 (苏打绿版)','2026-11-30 17:02:42','苏打绿');
INSERT INTO `t_play_history` VALUES (11,1,'admin',7,'小情歌 (苏打绿版)','2026-11-30 17:02:47','苏打绿');
INSERT INTO `t_play_history` VALUES (12,1,'admin',8,'小情歌','2026-11-30 17:02:51','陈楚生');
INSERT INTO `t_play_history` VALUES (13,1,'admin',2,'江南','2026-11-30 17:12:30','林俊杰');
INSERT INTO `t_play_history` VALUES (14,1,'admin',3,'当你','2026-11-30 17:12:33','林俊杰');
INSERT INTO `t_play_history` VALUES (15,1,'admin',6,'Love Love Love (live)','2026-11-30 17:23:55','刘耀文');
INSERT INTO `t_play_history` VALUES (16,5,'Cheney',2,'江南','2026-11-30 17:37:29','林俊杰');
INSERT INTO `t_play_history` VALUES (17,1,'admin',3,'当你','2026-11-30 17:54:31','林俊杰');
INSERT INTO `t_playlist` VALUES (1,'我的最爱',2);
INSERT INTO `t_playlist` VALUES (2,'测试歌单',1);
INSERT INTO `t_playlist_song` VALUES (1,1,1);
INSERT INTO `t_playlist_song` VALUES (2,1,2);
INSERT INTO `t_playlist_song` VALUES (3,2,2);
INSERT INTO `t_song` VALUES (1,'七里香','周杰伦','/music/Smell.mp3','https://p1.music.126.net/6y-UleORITEDbvrOLV0Q8A==/5639395138885805.jpg',4,4,'2026-11-24 16:48:45');
INSERT INTO `t_song` VALUES (2,'江南','林俊杰','/music/South.mp3','https://p2.music.126.net/fB6g-3uQ4-5x8x8x8x8x8A==/109951163079495450.jpg',3,0,'2026-11-24 16:48:45');
INSERT INTO `t_song` VALUES (3,'当你','林俊杰','/music/When_you.mp3','',3,0,'2026-11-30 10:43:04');
INSERT INTO `t_song` VALUES (4,'Love Story','Taylor Swift','https://music.163.com/song/media/outer/url?id=1969538016.mp3','',1,0,'2026-11-30 16:59:15');
INSERT INTO `t_song` VALUES (5,'Love','Keyshia Cole','https://music.163.com/song/media/outer/url?id=18902710.mp3','',1,0,'2026-11-30 16:59:19');
INSERT INTO `t_song` VALUES (6,'Love Love Love (live)','刘耀文','https://music.163.com/song/media/outer/url?id=3463596854.mp3','',2,1,'2026-11-30 16:59:21');
INSERT INTO `t_song` VALUES (7,'小情歌 (苏打绿版)','苏打绿','https://music.163.com/song/media/outer/url?id=1952285469.mp3','',2,0,'2026-11-30 17:02:42');
INSERT INTO `t_song` VALUES (8,'小情歌','陈楚生','https://music.163.com/song/media/outer/url?id=2725622134.mp3','',1,0,'2026-11-30 17:02:51');
INSERT INTO `t_song_stat` VALUES (253,'2026-11-24',1,1,4);
INSERT INTO `t_song_stat` VALUES (254,'2026-11-30',1,3,0);
INSERT INTO `t_song_stat` VALUES (255,'2026-11-30',2,3,0);
INSERT INTO `t_song_stat` VALUES (256,'2026-11-30',3,3,0);
INSERT INTO `t_song_stat` VALUES (257,'2026-11-30',4,1,0);
INSERT INTO `t_song_stat` VALUES (258,'2026-11-30',5,1,0);
INSERT INTO `t_song_stat` VALUES (259,'2026-11-30',6,2,1);
INSERT INTO `t_song_stat` VALUES (260,'2026-11-30',7,2,0);
INSERT INTO `t_song_stat` VALUES (261,'2026-11-30',8,1,0);
INSERT INTO `t_user` VALUES (1,'admin',NULL,'$2a$10$/dLE1iJdsM.IKrwFzsuqdOh6SdCG85QSNMIKPo7lYnVObl7jMKEpG','USER','2026-11-24 16:01:12');
INSERT INTO `t_user` VALUES (2,'陈志稳',NULL,'$2a$10$uScRkBcB1JZBdY7Pw9yiO.uJm5QuZjCj5ThijRwjxlI5zic/Y5ECW','USER','2026-11-24 16:48:44');
INSERT INTO `t_user` VALUES (5,'Cheney',NULL,'$2a$10$9.FKs3T1qlUVYzwHfx1a0.aH0bNMCYf348Oz5xaShDzeh3FOK7TG2','USER','2026-11-30 17:36:44');
INSERT INTO `t_verify_code` VALUES (1,'13615518211','330456','register','2026-11-30 17:52:52',0,0,'2026-11-30 17:47:52');

-- ============================================================
-- 收尾：把 AUTO_INCREMENT 对齐到现有最大 id 之后
-- ============================================================
ALTER TABLE t_user AUTO_INCREMENT = 10;
ALTER TABLE t_song AUTO_INCREMENT = 12;
ALTER TABLE t_playlist AUTO_INCREMENT = 3;
ALTER TABLE t_playlist_song AUTO_INCREMENT = 4;
ALTER TABLE t_play_history AUTO_INCREMENT = 21;
ALTER TABLE t_favorite AUTO_INCREMENT = 7;
ALTER TABLE t_comment AUTO_INCREMENT = 11;
ALTER TABLE t_download AUTO_INCREMENT = 2;
ALTER TABLE t_song_stat AUTO_INCREMENT = 268;
ALTER TABLE t_verify_code AUTO_INCREMENT = 2;

SET FOREIGN_KEY_CHECKS=1;