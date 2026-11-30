-- 云端初始数据（由 sql/cloud_init.sql 自动切分生成，勿手改）
SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS=0;

INSERT INTO `t_comment` VALUES (1,1,'七里香',1,'admin','你好','2026-11-24 16:29:52','周杰伦');
INSERT INTO `t_comment` VALUES (2,1,'七里香',1,'admin','Good','2026-11-24 16:40:33','周杰伦');
INSERT INTO `t_comment` VALUES (4,1,'七里香',1,'admin','hello','2026-11-24 16:59:53','周杰伦');
INSERT INTO `t_comment` VALUES (5,1,'七里香',1,'admin','1','2026-11-24 17:26:27','周杰伦');
INSERT INTO `t_comment` VALUES (6,6,'Love Love Love (live)',1,'admin','1','2026-11-30 17:23:59','刘耀文');
INSERT INTO `t_download` VALUES (1,1,1,'admin','七里香','周杰伦','2026-11-30 18:13:12');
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

SET FOREIGN_KEY_CHECKS=1;
