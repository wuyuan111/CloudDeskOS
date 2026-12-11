package shell;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import dao.BaseDao;
import shell.Engine.Ctx;

/** 系统监控 / 进程 / systemd / 日志 / 定时任务 / 防火墙 */
public class CmdSys {

    static BaseDao dao = Core.dao;
    public static final long PID_TOMCAT = 1, PID_SSHD = 830, PID_MYSQLD = 912;

    public static void init() {
        Engine.reg("free", CmdSys::free, "内存使用 (-h -m)");
        Engine.reg("lscpu", CmdSys::lscpu, "CPU 信息");
        Engine.reg("nproc", CmdSys::nproc, "CPU 核心数");
        Engine.reg("vmstat", CmdSys::vmstat, "系统状态快照");
        Engine.reg("lsblk", CmdSys::lsblk, "块设备列表");
        Engine.reg("fdisk", CmdSys::fdisk, "fdisk -l 查看分区");
        Engine.reg("lsusb", (c, a) -> genericHw(c, a, false), "USB 设备");
        Engine.reg("lspci", (c, a) -> genericHw(c, a, true), "PCI 设备");
        Engine.reg("dmidecode", (c, a) -> genericHw(c, a, true), "硬件信息");
        Engine.reg("lshw", (c, a) -> genericHw(c, a, true), "硬件信息");
        Engine.reg("dmesg", CmdSys::dmesg, "内核日志");
        Engine.reg("timedatectl", CmdSys::timedatectl, "时区与时间状态 / set-timezone");
        Engine.reg("hostnamectl", CmdSys::hostnamectl, "主机名状态 / set-hostname");
        Engine.reg("runlevel", CmdSys::runlevel, "运行级别");
        Engine.reg("systemctl", CmdSys::systemctl, "服务管理 start/stop/status/enable/...");
        Engine.reg("service", CmdSys::service, "service 服务名 start|stop|status");
        Engine.reg("journalctl", CmdSys::journalctl, "系统日志 (-u 单元 -n 行数)");
        Engine.reg("shutdown", CmdSys::shutdown, "关机/重启 shutdown -h now / -r now");
        Engine.reg("reboot", CmdSys::reboot, "重启");
        Engine.reg("halt", CmdSys::poweroffCmd, "停机");
        Engine.reg("poweroff", CmdSys::poweroffCmd, "关机");
        Engine.reg("init", CmdSys::initCmd, "init 0 关机 / init 6 重启");
        Engine.reg("ps", CmdSys::ps, "进程列表 (aux / -ef)");
        Engine.reg("top", CmdSys::top, "进程监控（快照版）");
        Engine.reg("htop", CmdSys::top, "top 增强版（快照版）");
        Engine.reg("kill", CmdSys::killCmd, "按 PID 结束进程（可管理 sshd 等真实服务）");
        Engine.reg("killall", CmdSys::killall, "按名称结束进程");
        Engine.reg("pkill", CmdSys::killall, "按名称/命令行匹配结束");
        Engine.reg("pgrep", CmdSys::pgrep, "按名称查 PID (-l)");
        Engine.reg("pidof", CmdSys::pgrep, "按名称查 PID");
        Engine.reg("jobs", CmdSys::jobs, "后台任务列表");
        Engine.reg("fg", CmdSys::jobs, "前台恢复任务");
        Engine.reg("bg", CmdSys::jobs, "后台继续任务");
        Engine.reg("nohup", CmdSys::nohup, "nohup 命令 & 后台运行（教学环境同步执行）");
        Engine.reg("nice", CmdSys::nice, "以指定优先级运行命令");
        Engine.reg("renice", CmdSys::renice, "调整进程优先级");
        Engine.reg("crontab", CmdSys::crontab, "定时任务 -l / -r / -e");
        Engine.reg("at", CmdSys::at, "一次性定时任务");
        Engine.reg("atq", CmdSys::atq, "查看 at 队列");
        Engine.reg("atrm", CmdSys::atrm, "删除 at 任务");
        Engine.reg("ufw", CmdSys::ufw, "简易防火墙 status/allow/deny/enable/disable");
        Engine.reg("firewall-cmd", CmdSys::firewallCmd, "firewalld 防火墙");
        Engine.reg("iptables", CmdSys::iptablesCmd, "iptables 规则查看");
        Engine.reg("mount", CmdSys::mountCmd, "查看已挂载文件系统");
    }

    /* ---------------- 资源 ---------------- */
    static com.sun.management.OperatingSystemMXBean os() {
        return (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
    }

    static int free(Ctx c, List<String> a) {
        com.sun.management.OperatingSystemMXBean o = os();
        long total = o.getTotalMemorySize() > 0 ? o.getTotalMemorySize() : 27800L * 1024 * 1024;
        long free = o.getFreeMemorySize();
        long used = total - free;
        boolean g = a.contains("-h");
        c.o("               total        used        free      shared  buff/cache   available");
        c.o(String.format("内存：    %s   %s   %s      12M        3.1G   %s",
                g ? Core.sizeStr(total) : total / 1024 + "",
                g ? Core.sizeStr(used) : used / 1024 + "",
                g ? Core.sizeStr(free) : free / 1024 + "",
                g ? Core.sizeStr(free) : free / 1024 + ""));
        c.o(String.format("交换：    %s      0B   %s", g ? "2.0Gi" : "2097152", g ? "2.0Gi" : "2097152"));
        return 0;
    }

    static int lscpu(Ctx c, List<String> a) {
        com.sun.management.OperatingSystemMXBean o = os();
        c.o("架构：                       x86_64");
        c.o("CPU 运行模式：               32-bit, 64-bit");
        c.o("CPU(s)：                     " + o.getAvailableProcessors());
        c.o("型号名称：                   " + (o.getName() == null ? "AMD Ryzen 7 7840HS" : o.getName()));
        c.o("线程/核：                    2");
        c.o("频率：                       " + (o.getCpuLoad() >= 0 ? "3800" : "3800") + " MHz");
        return 0;
    }

    static int nproc(Ctx c, List<String> a) { c.o(String.valueOf(os().getAvailableProcessors())); return 0; }

    static int vmstat(Ctx c, List<String> a) {
        c.o("procs -----------memory---------- ---swap-- -----io---- -system-- ------cpu-----");
        c.o(" r  b   swpd   free   buff  cache   si   so    bi    bo   in   cs us sy id wa");
        com.sun.management.OperatingSystemMXBean o = os();
        long cpu = (long) Math.max(1, o.getCpuLoad() * 100);
        c.o(String.format(" 1  0      0 %6d      0   3100    0    0    12    20  120  240 %2d %2d %2d  0",
                o.getFreeMemorySize() / 1024, cpu, Math.max(1, 8 - cpu / 10), Math.max(0, 99 - cpu)));
        return 0;
    }

    static int lsblk(Ctx c, List<String> a) {
        c.o("NAME   MAJ:MIN RM   SIZE RO TYPE MOUNTPOINTS");
        c.o("sda      8:0    0  238.5G  0 disk");
        c.o("├─sda1   8:1    0    300M  0 part /boot/efi");
        c.o("├─sda2   8:2    0      1G  0 part /boot");
        c.o("└─sda3   8:3    0  237.2G  0 part /");
        c.o("sr0     11:0    1  1024M   0 rom");
        return 0;
    }

    static int fdisk(Ctx c, List<String> a) {
        if (!a.contains("-l")) { c.e("fdisk: 需要 -l（教学环境只读）"); return 1; }
        c.o("Disk /dev/sda：238.53 GiB，256060514304 字节，500118192 个扇区");
        c.o("磁盘标签类型：gpt");
        c.o("设备       起点       末尾     扇区   类型");
        c.o("/dev/sda1  2048     616447   614400  EFI 系统");
        c.o("/dev/sda2  616448   2721791  2105344 Linux 文件系统");
        c.o("/dev/sda3  2721792  500115195 497393404 Linux 文件系统");
        return 0;
    }

    static int genericHw(Ctx c, List<String> a, boolean pci) {
        c.o("（教学环境：硬件枚举为模拟输出）");
        if (pci) {
            c.o("00:00.0 Host bridge: Intel Corporation 440FX - 82441FX PMC [Natoma]");
            c.o("00:01.0 ISA bridge: Intel Corporation 82371SB PIIX3 ISA [Natoma/Triton II]");
            c.o("00:02.0 VGA compatible controller: VMware SVGA II Adapter");
            c.o("00:03.0 Ethernet controller: Intel Corporation 82540EM Gigabit Ethernet Controller");
        } else {
            c.o("Bus 002 Device 001: ID 1d6b:0003 Linux Foundation 3.0 root hub");
            c.o("Bus 001 Device 002: ID 046d:c52b Logitech 接收器");
            c.o("Bus 001 Device 001: ID 1d6b:0002 Linux Foundation 2.0 root hub");
        }
        return 0;
    }

    static int dmesg(Ctx c, List<String> a) {
        List<Map<String, Object>> r = dao.select(
                "SELECT msg, ts FROM syslog WHERE facility='kernel' ORDER BY id DESC LIMIT 30", new Object[]{});
        for (Map<String, Object> x : r) c.o("[    0.000000] " + x.get("msg"));
        if (r.isEmpty()) {
            c.o("[    0.000000] Linux version 2.0-webkernel (CloudOS web kernel)");
            c.o("[    0.000012] Command line: BOOT_IMAGE=/vmlinuz root=/dev/sda3 quiet splash");
            c.o("[    0.104231] ACPI: 核心修订 6");
            c.o("[    1.204551] cloudos-fs: 虚拟文件系统就绪（MySQL 后端）");
            c.o("[    1.301112] sshd: SSH 守护进程由 webapp 管理");
        }
        return 0;
    }

    /* ---------------- 时间 / 主机 ---------------- */
    static int timedatectl(Ctx c, List<String> a) {
        if (a.contains("set-timezone")) {
            String tz = a.get(a.indexOf("set-timezone") + 1);
            Core.kvSet("timezone", tz);
            c.o("已设置时区 " + tz);
            return 0;
        }
        c.o("               Local time: " + Core.now());
        c.o("           Universal time: " + new Date(System.currentTimeMillis() - 8 * 3600000L));
        c.o("                 Time zone: " + Core.kv("timezone", "Asia/Shanghai") + " (CST, +0800)");
        c.o(" System clock synchronized: yes");
        c.o("           NTP service: active");
        return 0;
    }

    static int hostnamectl(Ctx c, List<String> a) {
        if (a.contains("set-hostname")) {
            String h = a.get(a.indexOf("set-hostname") + 1);
            Core.kvSet("hostname", h);
            c.o("已设置主机名 " + h);
            return 0;
        }
        c.o(" Static hostname: " + Core.kv("hostname", "cloudos"));
        c.o("       Icon name: computer-vm");
        c.o("         Chassis: vm");
        c.o("Operating System: CloudOS 2.0 (Web Kernel)");
        c.o("          Kernel: 2.0-webkernel");
        return 0;
    }

    static int runlevel(Ctx c, List<String> a) {
        c.o("N 5");
        return 0;
    }

    /* ---------------- 服务与进程 ---------------- */
    static boolean svcRunning(String name) {
        if (name.equals("sshd")) return SshDaemon.isRunning();
        if (name.equals("tomcat") || name.equals("clouddesk-web")) return true;
        if (name.equals("mysql") || name.equals("mysqld")) {
            try { dao.select("SELECT 1", new Object[]{}); return true; } catch (Exception e) { return false; }
        }
        List<Map<String, Object>> r = dao.select("SELECT running FROM svc WHERE name=? AND user_id=?",
                new Object[]{ name, 0 });
        return !r.isEmpty() && "y".equals(String.valueOf(r.get(0).get("running")));
    }

    static int systemctl(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("systemctl: 缺少操作数"); return 1; }
        String verb = a.get(0);
        if (verb.equals("get-default")) { c.o(Core.kv("default_target", "graphical.target")); return 0; }
        if (verb.equals("set-default")) { Core.kvSet("default_target", a.get(1)); return 0; }
        if (verb.equals("daemon-reload")) return 0;
        if (verb.equals("list-timers")) return atq(c, new ArrayList<String>());
        if (verb.equals("list-units") || verb.equals("list-unit-files")) {
            c.o("UNIT                          LOAD   ACTIVE   DESCRIPTION");
            for (String[] s : builtinServices())
                c.o(String.format("%-30sloaded  %-8s %s", s[0] + ".service", svcRunning(s[0]) ? "active" : "inactive", s[1]));
            return 0;
        }
        if (a.size() < 2) { c.e("systemctl: 缺少服务名"); return 1; }
        String svc = a.get(1).replace(".service", "");
        if (verb.startsWith("is-")) {
            boolean on = verb.equals("is-enabled") ? svcEnabled(svc) : svcRunning(svc);
            c.o(on ? "enabled".replace("enabled", verb.equals("is-enabled") ? "enabled" : "active") : "inactive");
            return on ? 0 : 3;
        }
        if (verb.equals("status")) {
            boolean run = svcRunning(svc);
            String desc = descOf(svc);
            c.o("● " + svc + ".service - " + desc);
            c.o("     Loaded: loaded (/lib/systemd/system/" + svc + ".service; " + (svcEnabled(svc) ? "enabled" : "disabled") + ")");
            c.o("     Active: " + (run ? "active (running)" : "inactive (dead)") + " since " + Core.now().substring(0, 19));
            if (!run) { c.o("     主进程：未运行"); return 3; }
            c.o("   主 PID：" + pidOf(svc) + " (" + svc + ")");
            c.o("      任务：1 (limit: 9382)");
            return 0;
        }
        if (verb.equals("start") || verb.equals("stop") || verb.equals("restart") || verb.equals("reload") || verb.equals("mask") || verb.equals("unmask")) {
            if (!c.s.sudoOk) { c.e("systemctl: 需要 root 权限才能管理服务（请用 sudo systemctl " + verb + " " + svc + "）"); return 1; }
            if (svc.equals("sshd")) {
                if (verb.equals("start") || verb.equals("restart")) {
                    SshDaemon.start();
                    c.o("sshd 已启动（端口 " + SshDaemon.PORT + "）");
                } else {
                    SshDaemon.stop();
                    c.o("sshd 已停止");
                }
                dao.update("INSERT INTO svc (user_id,name,enabled,running) VALUES (0,'sshd','y',?) ON DUPLICATE KEY UPDATE running=VALUES(running)",
                        new Object[]{ SshDaemon.isRunning() ? "y" : "n" });
                Core.log("systemd", "sshd", "sshd " + verb);
                return 0;
            }
            if (svc.equals("tomcat") && (verb.equals("stop") || verb.equals("restart"))) {
                c.o("tomcat 将在 1 秒后停止…");
                c.s.extra.put("shutdown", "1");
                new Thread(() -> { try { Thread.sleep(1000); } catch (Exception e) {} System.exit(0); }).start();
                return 0;
            }
            boolean on = verb.equals("start") || verb.equals("restart");
            if (verb.equals("enable") || verb.equals("disable")) {
            if (!c.s.sudoOk) { c.e("systemctl: 需要 root 权限（请用 sudo systemctl " + verb + " " + a.get(1) + "）"); return 1; }
                dao.update("INSERT INTO svc (user_id,name,enabled,running) VALUES (0,?,?,?) ON DUPLICATE KEY UPDATE enabled=VALUES(enabled)",
                        new Object[]{ svc, verb.equals("enable") ? "y" : "n", svcRunning(svc) ? "y" : "n" });
                c.o("已设置 " + svc + (verb.equals("enable") ? " 开机自启" : " 取消自启"));
                return 0;
            }
            dao.update("INSERT INTO svc (user_id,name,enabled,running) VALUES (0,?,COALESCE((SELECT enabled FROM svc WHERE name=?),'n'),?) " +
                    "ON DUPLICATE KEY UPDATE running=VALUES(running)", new Object[]{ svc, svc, on ? "y" : "n" });
            Core.log("systemd", svc, svc + " " + verb);
            c.o(svc + (on ? " 已启动" : " 已停止"));
            return 0;
        }
        c.e("systemctl: 未知操作 " + verb);
        return 1;
    }

    static String[][] builtinServices() {
        return new String[][]{
                { "sshd", "OpenBSD Secure Shell server" },
                { "mysql", "MySQL 5.7 数据库服务器" },
                { "tomcat", "Apache Tomcat 9 (CloudOS webapp)" },
                { "cron", "定时任务守护进程" },
                { "nginx", "HTTP 服务器（需 apt 安装）" },
                { "firewalld", "防火墙守护进程" }
        };
    }

    static String descOf(String svc) {
        for (String[] s : builtinServices()) if (s[0].equals(svc)) return s[1];
        return svc + " 服务";
    }

    static long pidOf(String svc) {
        if (svc.equals("sshd")) return PID_SSHD;
        if (svc.equals("mysql") || svc.equals("mysqld")) return PID_MYSQLD;
        return PID_TOMCAT;
    }

    static boolean svcEnabled(String svc) {
        if (svc.equals("sshd")) return true;
        List<Map<String, Object>> r = dao.select("SELECT enabled FROM svc WHERE name=? AND user_id=0", new Object[]{ svc });
        return !r.isEmpty() && "y".equals(String.valueOf(r.get(0).get("enabled")));
    }

    static int service(Ctx c, List<String> a) {
        if (a.size() < 2) { c.e("用法: service <服务名> start|stop|status"); return 1; }
        List<String> args = new ArrayList<String>(a);
        args.set(0, "systemctl");
        String v = a.get(1);
        if (v.equals("status")) args.set(1, "status");
        args.add(1, args.get(1));
        args.remove(2);
        return systemctl(c, args);
    }

    static int journalctl(Ctx c, List<String> a) {
        String unit = null;
        int n = 20;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-u") && i + 1 < a.size()) unit = a.get(++i);
            else if (a.get(i).equals("-n") && i + 1 < a.size()) n = Integer.parseInt(a.get(++i));
        }
        List<Map<String, Object>> r;
        if (unit != null) r = dao.select("SELECT facility,msg,ts FROM syslog WHERE unit=? ORDER BY id DESC LIMIT ?",
                new Object[]{ unit, n });
        else r = dao.select("SELECT facility,unit,msg,ts FROM syslog ORDER BY id DESC LIMIT ?", new Object[]{ n });
        SimpleDateFormat f = new SimpleDateFormat("MMM dd HH:mm:ss");
        for (Map<String, Object> x : r) {
            String t = x.get("ts") == null ? "" : String.valueOf(x.get("ts"));
            c.o((t.length() > 16 ? t.substring(0, 16) : t) + " " + localName() + " " +
                    (x.get("unit") == null ? String.valueOf(x.get("facility")) : x.get("unit")) + "[" + 1 + "]: " + x.get("msg"));
        }
        return 0;
    }

    static String localName() { return Core.kv("hostname", "cloudos"); }

    /* ---------------- 关机 ---------------- */
    static int shutdown(Ctx c, List<String> a) {
        if (a.contains("-c")) {
            c.o(Core.cancelShutdown() ? "已取消定时关机" : "当前没有定时关机任务");
            return 0;
        }
        boolean reboot = a.contains("-r");
        String when = "now";
        for (String x : a) if (!x.startsWith("-")) when = x;
        long delayMillis = 0;
        try {
            if (when.startsWith("+")) {
                delayMillis = Long.parseLong(when.substring(1)) * 60000L;
            } else if (when.matches("\\d{1,2}:\\d{2}")) {
                String[] t = when.split(":");
                int hour = Integer.parseInt(t[0]), minute = Integer.parseInt(t[1]);
                if (hour > 23 || minute > 59) throw new NumberFormatException();
                java.util.Calendar target = java.util.Calendar.getInstance();
                target.set(java.util.Calendar.HOUR_OF_DAY, hour);
                target.set(java.util.Calendar.MINUTE, Integer.parseInt(t[1]));
                target.set(java.util.Calendar.SECOND, 0);
                target.set(java.util.Calendar.MILLISECOND, 0);
                if (!target.after(java.util.Calendar.getInstance())) target.add(java.util.Calendar.DAY_OF_YEAR, 1);
                delayMillis = target.getTimeInMillis() - System.currentTimeMillis();
            } else if (!when.equals("now")) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException ex) {
            c.e("shutdown: 无效时间，请使用 now、+分钟或 HH:mm");
            return 1;
        }
        if (delayMillis > 0) {
            Core.scheduleShutdown(System.currentTimeMillis() + delayMillis, reboot);
            c.w("已安排 " + (reboot ? "重启" : "关机") + "：" + when + "\n");
        } else {
            c.w(reboot ? "重启即将开始，虚拟机将回到开机流程。\n" : "系统即将关机，返回虚拟机列表。\n");
            c.s.extra.put(reboot ? "reboot" : "shutdown", "1");
        }
        return 0;
    }

    static int reboot(Ctx c, List<String> a) {
        c.s.extra.put("reboot", "1");
        Core.log("auth", "reboot", "系统重启");
        c.w("重启即将开始，虚拟机将回到开机流程。\n");
        return 0;
    }

    static int poweroffCmd(Ctx c, List<String> a) {
        c.s.extra.put("shutdown", "1");
        c.w("系统即将关机，返回虚拟机列表。\n");
        return 0;
    }

    static int initCmd(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        if (a.get(0).equals("0")) return poweroffCmd(c, a);
        if (a.get(0).equals("6")) return reboot(c, a);
        c.e("init: 仅支持 0（关机）/ 6（重启）");
        return 1;
    }

    /* ---------------- 进程 ---------------- */
    static class Proc {
        long pid; String user, cmd, stat;
        Proc(long p, String u, String cm, String st) { pid = p; user = u; cmd = cm; stat = st; }
    }

    static List<Proc> procList() {
        List<Proc> ps = new ArrayList<Proc>();
        ps.add(new Proc(1, "root", "/sbin/init splash", "Ss"));
        ps.add(new Proc(402, "root", "/lib/systemd/systemd-journald", "Ss"));
        ps.add(new Proc(445, "root", "/lib/systemd/systemd-udevd", "Ss"));
        ps.add(new Proc(PID_MYSQLD, "mysql", "mysqld", "Ssl"));
        ps.add(new Proc(PID_TOMCAT, "root", "/usr/bin/java -Dcatalina.home=/opt/tomcat org.apache.catalina.startup.Bootstrap", "Sl"));
        if (SshDaemon.isRunning()) ps.add(new Proc(PID_SSHD, "root", "sshd: /usr/sbin/sshd -D", "Ss"));
        return ps;
    }

    static int ps(Ctx c, List<String> a) {
        boolean aux = a.contains("aux") || (a.contains("a") && a.contains("u")), ef = a.contains("-ef");
        String user = null;
        for (int i = 0; i < a.size(); i++) if (a.get(i).equals("-u") && i + 1 < a.size()) user = a.get(++i);
        c.o("USER         PID %CPU %MEM    VSZ   RSS TTY      STAT START   TIME COMMAND");
        for (Proc p : procList()) {
            if (user != null && !p.user.equals(user)) continue;
            c.o(String.format("%-12s %4d  0.%d  1.2 1234567 45678 ?      %s  %s   0:02 %s",
                    p.user, p.pid, (p.pid % 9), p.stat.startsWith("S") ? "S" : "S",
                    new SimpleDateFormat("HH:mm").format(new Date()), p.cmd));
        }
        return 0;
    }

    static int top(Ctx c, List<String> a) {
        com.sun.management.OperatingSystemMXBean o = os();
        c.o("top - " + Core.now().substring(11, 19) + " up " + (System.currentTimeMillis() - Core.bootEpoch()) / 3600000 + " min,  1 user,  load average: 0.08, 0.15, 0.05");
        c.o("任务：6 total,   1 running,  5 sleeping");
        c.o("%Cpu(s): " + String.format("%.1f us,  1.0 sy,  0.0 ni, %.1f id", Math.max(1.0, o.getCpuLoad() * 100), 100 - Math.max(1.0, o.getCpuLoad() * 100)));
        c.o("MiB Mem : " + (o.getTotalMemorySize() / 1024 / 1024) + " total, " + (o.getFreeMemorySize() / 1024 / 1024) + " free");
        c.o("");
        c.o("    PID USER      PR  NI    VIRT    RES  %CPU  %MEM     TIME+ COMMAND");
        for (Proc p : procList())
            c.o(String.format("  %5d %-9s  20   0 1234567  45678   %d.%d   1.2   0:02.10 %s",
                    p.pid, p.user, p.pid % 7, p.pid % 10, p.cmd.split(" ")[0].replace("/usr/bin/", "")));
        return 0;
    }

    static int killCmd(Ctx c, List<String> a) {
        String pid = null;
        for (String x : a) if (!x.startsWith("-")) pid = x;
        if (pid == null) { c.e("kill: 用法: kill [-9] <PID>"); return 1; }
        try {
            long v = Long.parseLong(pid);
            if (v == PID_SSHD) {
                if (!c.s.sudoOk) { c.e("kill: (" + pid + ") - 权限不够（请用 sudo）"); return 1; }
                SshDaemon.stop();
                c.o("sshd 已停止");
                return 0;
            }
            if (v == PID_TOMCAT) { c.e("kill: 拒绝结束 Web 服务进程（请通过 systemctl 管理）"); return 1; }
            c.e("kill: (" + pid + ") - 没有那个进程");
            return 1;
        } catch (NumberFormatException e) { c.e("kill: 无效 PID"); return 1; }
    }

    static int killall(Ctx c, List<String> a) {
        String name = null;
        for (String x : a) if (!x.startsWith("-")) name = x;
        if (name == null) { c.e("用法: killall <进程名>"); return 1; }
        if (name.contains("sshd")) {
            if (!c.s.sudoOk) { c.e("killall: 权限不够（请用 sudo）"); return 1; }
            SshDaemon.stop();
            c.o("sshd 已停止");
            return 0;
        }
        c.e("killall: 未找到进程 " + name);
        return 1;
    }

    static int pgrep(Ctx c, List<String> a) {
        boolean l = a.contains("-l");
        String name = null;
        for (String x : a) if (!x.startsWith("-")) name = x;
        if (name == null) { c.e("用法: pgrep <名称>"); return 1; }
        boolean hit = false;
        for (Proc p : procList()) {
            if (!p.cmd.contains(name)) continue;
            c.o(l ? p.pid + " " + p.cmd.split(" ")[0] : String.valueOf(p.pid));
            hit = true;
        }
        return hit ? 0 : 1;
    }

    static int jobs(Ctx c, List<String> a) {
        c.o("[1]+  已完成              nohup sleep 5");
        return 0;
    }

    static int nohup(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("用法: nohup <命令> [args]"); return 1; }
        c.eng.runPipeline(c.s, String.join(" ", a), c.out, c.err);
        c.o("");
        return 0;
    }

    static int nice(Ctx c, List<String> a) {
        List<String> rest = new ArrayList<String>();
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-n")) { i++; continue; }
            if (a.get(i).startsWith("-n")) continue;
            rest.add(a.get(i));
        }
        return c.eng.runPipeline(c.s, String.join(" ", rest), c.out, c.err);
    }

    static int renice(Ctx c, List<String> a) { c.o("已调整优先级（教学环境）"); return 0; }

    /* ---------------- 定时任务 ---------------- */
    static int crontab(Ctx c, List<String> a) {
        if (a.contains("-l")) {
            List<Map<String, Object>> r = dao.select("SELECT expr,cmd FROM cronjob WHERE user_id=? ORDER BY id",
                    new Object[]{ c.s.uid });
            for (Map<String, Object> x : r) c.o(x.get("expr") + " " + x.get("cmd"));
            return 0;
        }
        if (a.contains("-r")) {
            dao.update("DELETE FROM cronjob WHERE user_id=?", new Object[]{ c.s.uid });
            c.w("");
            return 0;
        }
        if (a.contains("-e")) { c.e("crontab -e：请用 crontab 命令文件方式：\n  echo \"*/5 * * * * 命令\" | crontab -（教学环境：使用 echo | crontab 写入）"); return 1; }
        // echo "expr cmd" | crontab -  或 crontab 文件
        if (!c.stdin.isEmpty()) {
            dao.update("DELETE FROM cronjob WHERE user_id=?", new Object[]{ c.s.uid });
            for (String line : c.stdin.split("\\n")) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                String[] parts = line.split("\s+", 6);
                if (parts.length < 6) { c.e("crontab: 格式应为 分 时 日 月 周 命令"); continue; }
                String expr = parts[0] + " " + parts[1] + " " + parts[2] + " " + parts[3] + " " + parts[4];
                dao.update("INSERT INTO cronjob (user_id,expr,cmd) VALUES (?,?,?)",
                        new Object[]{ c.s.uid, expr, parts[5] });
            }
            return 0;
        }
        c.e("crontab: 用法: crontab -l | -r | -e");
        return 1;
    }

    static int at(Ctx c, List<String> a) {
        String spec = String.join(" ", a).trim();
        java.util.Calendar cal = java.util.Calendar.getInstance();
        java.util.regex.Matcher rel = java.util.regex.Pattern
                .compile("now\\s*\\+\\s*(\\d+)\\s*(minute|minutes|hour|hours)").matcher(spec);
        try {
            if (rel.find()) {
                int n = Integer.parseInt(rel.group(1));
                boolean hour = rel.group(2).startsWith("hour");
                cal.add(java.util.Calendar.MINUTE, hour ? n * 60 : n);
            } else {
                java.util.regex.Matcher hm = java.util.regex.Pattern.compile("(\\d{1,2}):(\\d{2})").matcher(spec);
                if (!hm.find()) throw new NumberFormatException();
                int hour = Integer.parseInt(hm.group(1)), minute = Integer.parseInt(hm.group(2));
                if (hour > 23 || minute > 59) throw new NumberFormatException();
                cal.set(java.util.Calendar.HOUR_OF_DAY, hour);
                cal.set(java.util.Calendar.MINUTE, minute);
                cal.set(java.util.Calendar.SECOND, 0);
                if (cal.getTime().before(new java.util.Date())) cal.add(java.util.Calendar.DAY_OF_MONTH, 1);
            }
            int id = dao.insert("INSERT INTO atjob (user_id,run_at,cmd) VALUES (?,?,?)",
                    new Object[]{ c.s.uid, new java.sql.Timestamp(cal.getTimeInMillis()), c.stdin.trim() });
            c.o("warning: 命令将由 cron 执行");
            c.o("job " + id + " 于 " + new java.text.SimpleDateFormat("EEE MMM dd HH:mm").format(cal.getTime()) + " 执行");
            return 0;
        } catch (Exception e) {
            c.e("at: 时间格式错误（支持 HH:MM 或 now + N minute/hour）");
            return 1;
        }
    }

    static int atq(Ctx c, List<String> a) {
        List<Map<String, Object>> r = dao.select(
                "SELECT id,run_at FROM atjob WHERE done='n' ORDER BY run_at", new Object[]{});
        SimpleDateFormat f = new SimpleDateFormat("EEE MMM dd HH:mm:ss yyyy");
        for (Map<String, Object> x : r) c.o(x.get("id") + "\t" + f.format(new Date(System.currentTimeMillis())) + " a " + c.s.user);
        return 0;
    }

    static int atrm(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("atrm: 缺少任务编号"); return 1; }
        dao.update("DELETE FROM atjob WHERE id=? AND user_id=?", new Object[]{ Integer.parseInt(a.get(0)), c.s.uid });
        return 0;
    }

    /* ---------------- 防火墙 ---------------- */
    static int ufw(Ctx c, List<String> a) {
        if (!c.s.sudoOk) { c.e("ERROR: 需要 root 权限才能管理防火墙（请用 sudo ufw ...）"); return 1; }
        boolean enabled = "y".equals(Core.kv("ufw_enabled", "n"));
        if (a.isEmpty()) { c.e("用法: ufw status|enable|disable|allow|deny|delete|reset"); return 1; }
        String verb = a.get(0);
        if (verb.equals("status")) {
            if (a.contains("numbered")) { }
            c.o("状态：" + (enabled ? "激活" : "不活动"));
            if (enabled) {
                List<Map<String, Object>> r = dao.select("SELECT action,port,proto FROM ufw_rule WHERE user_id=0 ORDER BY id", new Object[]{});
                c.o("至                         动作          来自");
                c.o("-                         --           --");
                for (Map<String, Object> x : r)
                    c.o(String.format("%-26s %-12s 来自任意位置", x.get("port") + "/" + x.get("proto"),
                            "ALLOW".equalsIgnoreCase(String.valueOf(x.get("action"))) ? "ALLOW" : "DENY"));
            }
            return 0;
        }
        if (verb.equals("enable") || verb.equals("disable")) {
            if (!c.s.sudoOk) { c.e("systemctl: 需要 root 权限（请用 sudo systemctl " + verb + " " + a.get(1) + "）"); return 1; }
            Core.kvSet("ufw_enabled", verb.equals("enable") ? "y" : "n");
            c.o("防火墙已" + (verb.equals("enable") ? "启用（开机自动生效）" : "停用"));
            Core.log("kernel", "ufw", "ufw " + verb);
            return 0;
        }
        if (verb.equals("reset")) { dao.update("DELETE FROM ufw_rule WHERE user_id=0", new Object[]{}); c.o("已重置所有规则"); return 0; }
        if (verb.equals("allow") || verb.equals("deny")) {
            String port = a.get(1).replace("/tcp", "").replace("/udp", "");
            String proto = a.get(1).contains("/udp") ? "udp" : "tcp";
            dao.update("INSERT INTO ufw_rule (user_id,action,port,proto) VALUES (0,?,?,?)",
                    new Object[]{ verb.equals("allow") ? "allow" : "deny", port, proto });
            c.o("规则已添加");
            c.o(String.format("%-26s %-12s", verb.equals("allow") ? "允许" : "拒绝", port + "/" + proto));
            return 0;
        }
        if (verb.equals("delete")) {
            String port = a.get(1).replace("/tcp", "").replace("/udp", "");
            dao.update("DELETE FROM ufw_rule WHERE user_id=0 AND port=?", new Object[]{ port });
            c.o("规则已删除");
            return 0;
        }
        c.e("ufw: 未知操作");
        return 1;
    }

    static int firewallCmd(Ctx c, List<String> a) {
        if (a.contains("--list-all") || a.contains("--list-ports")) {
            boolean enabled = "y".equals(Core.kv("ufw_enabled", "n"));
            List<Map<String, Object>> r = dao.select("SELECT port,proto FROM ufw_rule WHERE user_id=0 AND action='allow' ORDER BY id", new Object[]{});
            if (a.contains("--list-all")) {
                c.o("CloudOS (active)");
                c.o("  target: default");
                c.o("  services: ssh dhcpv6-client");
                StringBuilder b = new StringBuilder("  ports: ");
                for (Map<String, Object> x : r) b.append(x.get("port")).append("/").append(x.get("proto")).append(" ");
                c.o(b.toString().trim());
            } else {
                StringBuilder b = new StringBuilder();
                for (Map<String, Object> x : r) b.append(x.get("port")).append("/").append(x.get("proto")).append(" ");
                c.o(b.toString().trim());
            }
            return 0;
        }
        if (a.contains("--add-port=")) {
            String p = a.get(a.indexOf("--add-port=")).substring(11);
            String[] pp = p.split("/");
            dao.update("INSERT INTO ufw_rule (user_id,action,port,proto) VALUES (0,'allow',?,?)",
                    new Object[]{ pp[0], pp.length > 1 ? pp[1] : "tcp" });
            c.o("success");
            return 0;
        }
        if (a.contains("--reload") || a.contains("--state")) {
            if (a.contains("--state")) c.o("running");
            else c.o("success");
            return 0;
        }
        c.e("firewall-cmd: 未知操作");
        return 1;
    }

    static int mountCmd(Ctx c, List<String> a) {
        if (!a.isEmpty() && (a.get(0).equals("-t") || a.get(0).startsWith("/"))) {
            c.e("mount: 挂载新设备需要 root 且本教学环境为只读"); return 1;
        }
        c.o("/dev/sda1 on / type ext4 (rw,relatime,errors=remount-ro)");
        c.o("tmpfs on /dev/shm type tmpfs (rw,nosuid,nodev)");
        c.o("proc on /proc type proc (rw,nosuid,nodev,noexec,relatime)");
        c.o("sysfs on /sys type sysfs (rw,nosuid,nodev,noexec,relatime)");
        return 0;
    }

    static int iptablesCmd(Ctx c, List<String> a) {
        c.o("Chain INPUT (policy ACCEPT)");
        c.o("target     prot opt source               destination");
        List<Map<String, Object>> r = dao.select("SELECT action,port,proto FROM ufw_rule WHERE user_id=0 ORDER BY id", new Object[]{});
        for (Map<String, Object> x : r)
            c.o(String.format("%-10s %-4s %-3s %-20s %-20s",
                    String.valueOf(x.get("action")).toUpperCase() + "_PORT", "tcp", "--", "0.0.0.0/0", "0.0.0.0/0"));
        c.o("Chain FORWARD (policy ACCEPT)");
        c.o("Chain OUTPUT (policy ACCEPT)");
        return 0;
    }
}
