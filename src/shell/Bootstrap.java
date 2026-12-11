package shell;

import java.util.Calendar;
import java.util.List;
import java.util.Map;

import javax.servlet.ServletContextEvent;
import javax.servlet.ServletContextListener;
import javax.servlet.annotation.WebListener;

import dao.BaseDao;

/** 启动引导：初始化系统文件树、启动真实 SSH 服务、启动 cron/at 定时执行线程 */
@WebListener
public class Bootstrap implements ServletContextListener {

    private static Thread cronThread;
    private static volatile boolean running = false;

    @Override
    public void contextInitialized(ServletContextEvent sce) {
        /* 注入 ServletContext：上传文件的相对路径需要在运行时解析成实际磁盘位置 */
        try { service.FsService.setServletContext(sce.getServletContext()); } catch (Exception ignore) { }
        try {
            Core.initSystemTree();
            Core.log("kernel", "kernel", "CloudOS web-kernel 启动，虚拟文件系统就绪");
        } catch (Exception e) { /* 数据库暂不可用时跳过，登录后会再初始化 */ }
        SshDaemon.start();
        running = true;
        cronThread = new Thread(() -> {
            while (running) {
                try {
                    tick();
                } catch (Exception e) { /* 单轮失败不影响下一轮 */ }
                try { Thread.sleep(20000); } catch (InterruptedException e) { return; }
            }
        }, "cloudos-cron");
        cronThread.setDaemon(true);
        cronThread.start();
    }

    @Override
    public void contextDestroyed(ServletContextEvent sce) {
        running = false;
        if (cronThread != null) cronThread.interrupt();
        SshDaemon.stop();
    }

    private static final BaseDao dao = new BaseDao();
    private static final Map<Object, String> CRON_LAST = new java.util.HashMap<Object, String>();   // cron 同分钟去重

    /** cron/at 一轮检查 */
    static void tick() {
        // at：到期执行
        List<Map<String, Object>> ats = dao.select(
                "SELECT id,user_id,cmd FROM atjob WHERE done='n' AND run_at <= NOW()", new Object[]{});
        for (Map<String, Object> j : ats) {
            /* 原子认领：多实例同时扫描时只有一个能执行 */
            int claimed = dao.update("UPDATE atjob SET done='y' WHERE id=? AND done='n'", new Object[]{ j.get("id") });
            if (claimed == 0) continue;
            exec(((Number) j.get("user_id")).intValue(), String.valueOf(j.get("cmd")));
            Core.log("cron", "at", "执行 at 任务 #" + j.get("id"));
        }
        // cron：匹配 crontab 表达式
        Calendar now = Calendar.getInstance();
        List<Map<String, Object>> jobs = dao.select("SELECT id,user_id,expr,cmd FROM cronjob", new Object[]{});
        String minuteKey = String.valueOf(System.currentTimeMillis() / 60000L);
        for (Map<String, Object> j : jobs) {
            if ((String.valueOf(j.get("id")) + "@" + minuteKey).equals(CRON_LAST.get(j.get("id")))) continue;  // 同一实例内去重
            String expr = String.valueOf(j.get("expr"));
            if (expr.startsWith("@")) {
                if (!expr.startsWith("@reboot") && !expr.startsWith("@daily") && !expr.startsWith("@hourly")) continue;
                int minute = now.get(Calendar.MINUTE), hour = now.get(Calendar.HOUR_OF_DAY);
                if (expr.startsWith("@reboot")) continue; // 已由启动逻辑覆盖
                if (expr.startsWith("@daily") && minute == 0 && hour == 0
                        || expr.startsWith("@hourly") && minute == 0) {
                    if (!claim(j, minuteKey)) continue;
                    exec(((Number) j.get("user_id")).intValue(), String.valueOf(j.get("cmd")));
                    CRON_LAST.put(j.get("id"), String.valueOf(j.get("id")) + "@" + minuteKey);
                    Core.log("cron", "cron", "执行定时任务 " + expr + " " + j.get("cmd"));
                }
                continue;
            }
            String[] f = expr.trim().split("\\s+");
            if (f.length < 5) continue;
            if (!fieldMatch(f[0], now.get(Calendar.MINUTE))) continue;
            if (!fieldMatch(f[1], now.get(Calendar.HOUR_OF_DAY))) continue;
            if (!fieldMatch(f[2], now.get(Calendar.DAY_OF_MONTH))) continue;
            if (!fieldMatch(f[3], now.get(Calendar.MONTH) + 1)) continue;
            if (!fieldMatch(f[4], now.get(Calendar.DAY_OF_WEEK) - 1 == 0 ? 7 : now.get(Calendar.DAY_OF_WEEK) - 1)) continue;
            if (!claim(j, minuteKey)) continue;
            CRON_LAST.put(j.get("id"), String.valueOf(j.get("id")) + "@" + minuteKey);
            exec(((Number) j.get("user_id")).intValue(), String.valueOf(j.get("cmd")));
            Core.log("cron", "cron", "执行定时任务 " + expr + " " + j.get("cmd"));
        }
    }

    /** 多实例去重：同一任务同一分钟只允许一个实例执行（数据库唯一键） */
    static boolean claim(Map<String, Object> job, String minuteKey) {
        int n = dao.update("INSERT IGNORE INTO cron_fire (job_id, minute) VALUES (?,?)",
                new Object[]{ job.get("id"), minuteKey });
        if (n > 0 && Math.random() < 0.02) {
            dao.update("DELETE FROM cron_fire WHERE minute < ?", new Object[]{ minuteKey.substring(0, minuteKey.length() - 4) + "0000" });
        }
        return n > 0;
    }

    /** 分钟字段：* ，列表 a,b ，步进 *\/n ，范围 a-b */
    static boolean fieldMatch(String spec, int value) {
        for (String part : spec.split(",")) {
            int step = 1;
            String range = part;
            if (part.startsWith("*/")) { step = Integer.parseInt(part.substring(2)); range = "*"; }
            else if (part.contains("/")) { String[] p = part.split("/"); step = Integer.parseInt(p[1]); range = p[0]; }
            int from = 0, to = 59;
            if (range.equals("*")) { from = 0; to = 200; }
            else if (range.contains("-")) { String[] p = range.split("-"); from = Integer.parseInt(p[0]); to = Integer.parseInt(p[1]); }
            else { from = to = Integer.parseInt(range); }
            for (int v = from; v <= to; v += step) if (v == value) return true;
        }
        return false;
    }

    static void exec(int uid, String cmd) {
        try {
            Engine eng = new Engine();
            Core.Session s = new Core.Session();
            s.uid = uid;
            List<Map<String, Object>> r = dao.select("SELECT username FROM user WHERE id=?", new Object[]{ uid });
            s.user = r.isEmpty() ? "user" : String.valueOf(r.get(0).get("username"));
            s.cwd = Core.comps("/home/" + s.user);
            Core.initSystemTree();
            eng.runLine(s, cmd);
        } catch (Exception e) { Core.log("cron", "cron", "任务执行失败: " + e.getMessage()); }
    }
}
