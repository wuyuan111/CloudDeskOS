-- ================================================================
-- CloudDesk OS Shell 引擎升级脚本（终端命令全量复刻 + SSH）
-- 在已有 clouddesk 库上执行一次即可：
--   Get-Content db/upgrade_shell.sql | docker exec -i mysql57 mysql -uroot -p123456 --default-character-set=utf8mb4
-- ================================================================
USE clouddesk;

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

-- cron 多实例去重（同一任务同一分钟只执行一次）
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
