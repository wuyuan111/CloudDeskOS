-- ================================================================
-- CloudDesk OS 数据库初始化脚本（最终版）
-- 面向初学者的 Linux 学习系统
-- 字符集: utf8mb4（支持中文与 Emoji）
-- 用法（Docker MySQL）:
--   Get-Content db/init.sql | docker exec -i mysql57 mysql -uroot -p123456 --default-character-set=utf8mb4
-- ================================================================
CREATE DATABASE IF NOT EXISTS clouddesk
  DEFAULT CHARACTER SET utf8mb4 COLLATE utf8mb4_general_ci;
USE clouddesk;

-- ================================================================
-- 警告：本脚本是破坏性的。
-- 下面的 DROP TABLE 会删除 user / fsnode 表及全部账号和文件数据，
-- 执行前请先备份数据库；不要在生产环境直接运行。
-- ================================================================

-- ----------------------------------------------------------------
-- 1. 用户表
-- ----------------------------------------------------------------
DROP TABLE IF EXISTS user;
CREATE TABLE user (
  id         INT PRIMARY KEY AUTO_INCREMENT,
  username   VARCHAR(50)  NOT NULL UNIQUE COMMENT '用户名',
  password   VARCHAR(64)  NOT NULL COMMENT 'MD5加盐后的密码（见 util/MD5Util）',
  quota      BIGINT       NOT NULL DEFAULT 209715200 COMMENT '磁盘配额(字节)，默认200MB',
  used       BIGINT       NOT NULL DEFAULT 0 COMMENT '已用空间(字节)',
  wallpaper  INT          NOT NULL DEFAULT 0 COMMENT '壁纸编号：0-6内置，>=100 为自定义壁纸',
  accent     VARCHAR(20)  NOT NULL DEFAULT '#e95420' COMMENT '主题色'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ----------------------------------------------------------------
-- 2. 虚拟文件系统表（parent_id 树形结构）
--    parent_id=0 表示根目录（我的电脑/主文件夹）
--    deleted='y' 表示已在回收站
--    type='f' 且 path 非空 表示上传的二进制文件（内容在磁盘 uploads/ 下）
-- ----------------------------------------------------------------
DROP TABLE IF EXISTS fsnode;
CREATE TABLE fsnode (
  id         INT PRIMARY KEY AUTO_INCREMENT,
  user_id    INT          NOT NULL COMMENT '所属用户',
  parent_id  INT          NOT NULL DEFAULT 0 COMMENT '父节点id，0表示根目录',
  name       VARCHAR(255) NOT NULL COMMENT '名称',
  type       CHAR(1)      NOT NULL COMMENT 'd=目录 f=文件',
  content    TEXT         COMMENT '文本文件内容',
  path       VARCHAR(500) COMMENT '二进制文件在磁盘上的路径',
  fsize      BIGINT       NOT NULL DEFAULT 0 COMMENT '文件字节数',
  deleted    CHAR(1)      NOT NULL DEFAULT 'n' COMMENT 'y=回收站 n=正常',
  created_at DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_user_parent (user_id, parent_id),
  KEY idx_user_deleted (user_id, deleted),
  KEY idx_user_name (user_id, parent_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- ----------------------------------------------------------------
-- 初始数据
-- ----------------------------------------------------------------
-- 演示账号：admin / 123456，coder01 / 123456
-- MD5加盐规则见 util/MD5Util.java：md5(首字符 + "clouddesk" + 剩余部分)
INSERT INTO user (username, password, quota, used, wallpaper, accent) VALUES
  ('admin',   '3e0708639eb2ba5a9cca1b9e55afcd3d', 209715200, 0, 0, '#e95420'),
  ('coder01', '3e0708639eb2ba5a9cca1b9e55afcd3d', 209715200, 0, 0, '#e95420');

-- 默认目录在用户首次登录时由 FsService.initHome() 自动创建：
--   我的文档/（含 欢迎.txt）、图片/、音乐/

-- ================ Shell 引擎扩展表（升级脚本 db/upgrade_shell.sql 同内容） ================


-- 文件权限（数字三位，如 644 / 755），目录默认 755
ALTER TABLE fsnode ADD COLUMN perms CHAR(3) NOT NULL DEFAULT '755';
UPDATE fsnode SET perms='644' WHERE type='f';

-- 软链接目标（type='f' 且 link_target 非空 表示软链接）
ALTER TABLE fsnode ADD COLUMN link_target VARCHAR(500) NULL;

-- 会话/系统级键值（主机名、时区、默认运行级别等）
CREATE TABLE IF NOT EXISTS kv (
  k VARCHAR(64) PRIMARY KEY,
  v VARCHAR(255) NOT NULL
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 软件包表（apt/yum/dpkg/pacman... 真实入库）
CREATE TABLE IF NOT EXISTS pkg (
  id INT PRIMARY KEY AUTO_INCREMENT,
  user_id INT NOT NULL,
  name VARCHAR(100) NOT NULL,
  version VARCHAR(50) NOT NULL DEFAULT '1.0',
  size BIGINT NOT NULL DEFAULT 0,
  manager VARCHAR(20) NOT NULL DEFAULT 'apt',
  installed_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  UNIQUE KEY uk_user_pkg (user_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- systemd 服务状态
CREATE TABLE IF NOT EXISTS svc (
  user_id INT NOT NULL,
  name VARCHAR(64) NOT NULL,
  enabled CHAR(1) NOT NULL DEFAULT 'n',
  running CHAR(1) NOT NULL DEFAULT 'n',
  PRIMARY KEY (user_id, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 定时任务（crontab，真实定时执行）
CREATE TABLE IF NOT EXISTS cronjob (
  id INT PRIMARY KEY AUTO_INCREMENT,
  user_id INT NOT NULL,
  expr VARCHAR(100) NOT NULL,
  cmd TEXT NOT NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 系统日志（journalctl / var/log 真实来源）
CREATE TABLE IF NOT EXISTS syslog (
  id INT PRIMARY KEY AUTO_INCREMENT,
  user_id INT NULL,
  facility VARCHAR(20) NOT NULL DEFAULT 'systemd',  -- auth / systemd / cron / kernel / apt
  level VARCHAR(10) NOT NULL DEFAULT 'info',
  unit VARCHAR(64) NULL,
  msg TEXT NOT NULL,
  ts DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_user_ts (user_id, ts)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- at 一次性任务
CREATE TABLE IF NOT EXISTS atjob (
  id INT PRIMARY KEY AUTO_INCREMENT,
  user_id INT NOT NULL,
  run_at DATETIME NOT NULL,
  cmd TEXT NOT NULL,
  done CHAR(1) NOT NULL DEFAULT 'n'
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- cron 多实例去重
CREATE TABLE IF NOT EXISTS cron_fire (
  job_id INT NOT NULL,
  minute VARCHAR(16) NOT NULL,
  PRIMARY KEY (job_id, minute)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- locate 索引
CREATE TABLE IF NOT EXISTS locate_db (
  user_id INT NOT NULL,
  path VARCHAR(1000) NOT NULL,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  KEY idx_user (user_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 防火墙规则（ufw）
CREATE TABLE IF NOT EXISTS ufw_rule (
  id INT PRIMARY KEY AUTO_INCREMENT,
  user_id INT NOT NULL,
  action VARCHAR(10) NOT NULL DEFAULT 'allow',
  port VARCHAR(30) NOT NULL,
  proto VARCHAR(10) NOT NULL DEFAULT 'tcp',
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

INSERT INTO kv (k,v) VALUES
  ('hostname','cloudos'),
  ('timezone','Asia/Shanghai'),
  ('default_target','graphical.target'),
  ('ufw_enabled','n')
ON DUPLICATE KEY UPDATE v=VALUES(v);
