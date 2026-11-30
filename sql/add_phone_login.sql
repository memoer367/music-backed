-- ============================================================
-- 手机号登录 / 注册 所需表结构
-- 用 root 账号在 Navicat 里执行一次即可（music_app 没有改表权限）
-- ============================================================
USE music_db;

-- 1) 用户表增加手机号列（唯一索引；老账号 phone 为空，不影响现有登录）
ALTER TABLE t_user
    ADD COLUMN phone VARCHAR(20) NULL COMMENT '手机号' AFTER username,
    ADD UNIQUE KEY uk_user_phone (phone);

-- 2) 短信验证码表
CREATE TABLE IF NOT EXISTS t_verify_code
(
    id          BIGINT      NOT NULL AUTO_INCREMENT,
    phone       VARCHAR(20) NOT NULL COMMENT '手机号',
    code        VARCHAR(6)  NOT NULL COMMENT '6 位验证码',
    scene       VARCHAR(20) NOT NULL COMMENT 'login=登录 register=注册',
    expire_time DATETIME    NOT NULL COMMENT '过期时间',
    used        TINYINT     NOT NULL DEFAULT 0 COMMENT '0 未使用 1 已使用',
    fail_count  TINYINT     NOT NULL DEFAULT 0 COMMENT '输错次数（防爆破）',
    create_time DATETIME    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (id),
    KEY idx_phone_scene (phone, scene)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4;

-- 3) 给老账号绑一个手机号（可选，把号码换成你自己的）
-- UPDATE t_user SET phone = '13800000000' WHERE username = 'admin';
