-- ============================================================
-- 下载记录表（「⬇ 下载记录」页签 + 每次下载落库）
-- 用 root 账号在 Navicat 里执行（music_app 没有 CREATE 权限）
-- 执行完刷新一下页面，点「⬇ 下载」就会在 t_download 里多一行记录
-- ============================================================

CREATE TABLE IF NOT EXISTS t_download (
    download_id   INT          NOT NULL AUTO_INCREMENT,
    user_id       INT          NOT NULL,
    song_id       INT          NOT NULL,
    username      VARCHAR(50)  NOT NULL DEFAULT '',
    song_name     VARCHAR(100) NOT NULL DEFAULT '',
    artist_name   VARCHAR(50)  NOT NULL DEFAULT '',
    download_time DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (download_id),
    KEY idx_download_user (user_id),
    KEY idx_download_song (song_id),
    KEY idx_download_time (download_time)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COMMENT = '歌曲下载记录';

-- 可选：验证用（随便挑一首本地歌记一条，5 秒后如果不需要可以删掉）
-- INSERT INTO t_download(user_id, song_id, username, song_name, artist_name)
-- SELECT 1, 1, username, '七里香', '周杰伦' FROM t_user WHERE user_id = 1;

-- 查看下载记录
-- SELECT * FROM t_download ORDER BY download_time DESC;
