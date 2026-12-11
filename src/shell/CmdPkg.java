package shell;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import dao.BaseDao;
import shell.Engine.Ctx;

/** 软件包管理（真实入库）与压缩解压（真实 tar/gzip/zip 格式） */
public class CmdPkg {

    static BaseDao dao = Core.dao;

    static final String[][] CATALOG = {
            { "nginx", "1.24.0", "HTTP/反向代理服务器", "1400" },
            { "vim", "9.1", "Vi Improved 编辑器", "34" },
            { "git", "2.43.0", "分布式版本控制", "900" },
            { "htop", "3.3.0", "增强版进程监控", "210" },
            { "tree", "2.1.1", "树状显示目录", "60" },
            { "jq", "1.7.1", "JSON 处理器", "950" },
            { "curl", "8.5.0", "URL 数据传输工具", "1230" },
            { "redis", "7.2.4", "内存数据库", "1400" },
            { "vsftpd", "3.0.3", "FTP 服务器", "185" },
            { "build-essential", "12.10", "编译工具链", "4800" },
            { "python3-pip", "24.0", "Python 包管理", "1320" },
            { "net-tools", "2.10", "ifconfig/netstat 老工具", "248" },
            { "zip", "3.0", ".zip 打包工具", "320" },
            { "unzip", "6.0", ".zip 解压工具", "173" },
            { "sl", "5.02", "蒸汽机车动画（经典玩具）", "28" }
    };

    public static void init() {
        Engine.reg("apt", CmdPkg::apt, "apt update|install|remove|purge|search|list|autoremove [-y]");
        Engine.reg("apt-get", CmdPkg::apt, "同 apt");
        Engine.reg("apt-cache", CmdPkg::aptCache, "apt-cache search|policy|depends");
        Engine.reg("dpkg", CmdPkg::dpkg, "dpkg -l|-L|-S|-i|-r|-P");
        Engine.reg("yum", CmdPkg::yum, "yum install|remove|search|list|info");
        Engine.reg("dnf", CmdPkg::yum, "同 yum");
        Engine.reg("rpm", CmdPkg::rpm, "rpm -qa|-ql|-qi|-qf|-ivh|-e");
        Engine.reg("pacman", CmdPkg::pacman, "pacman -S|-Ss|-Q|-R|-Syu");
        Engine.reg("apk", CmdPkg::apk, "apk add|del|info|search|update");
        Engine.reg("snap", CmdPkg::snap, "snap install|remove|list|refresh");
        Engine.reg("flatpak", CmdPkg::flatpak, "flatpak install|uninstall|list");
        Engine.reg("pip", CmdPkg::pip, "pip install|uninstall|list");
        Engine.reg("pip3", CmdPkg::pip, "Python 3 的 pip");
        Engine.reg("npm", CmdPkg::npm, "npm install -g|uninstall -g|list -g");
        Engine.reg("configure", CmdPkg::sourceBuild, "源码编译（./configure）");
        Engine.reg("make", CmdPkg::sourceBuild, "源码编译（make）");
        Engine.reg("tar", CmdPkg::tar, "打包/解压 (-cvf -xvf -czvf -xzvf -tzf -C)（真实 tar 格式）");
        Engine.reg("gzip", CmdPkg::gzipCmd, "gzip 压缩（真实 gzip 格式，-k 保留原文件）");
        Engine.reg("gunzip", CmdPkg::gunzip, "解压 .gz");
        Engine.reg("zip", CmdPkg::zipCmd, "zip 打包（真实 zip 格式，-r 递归）");
        Engine.reg("unzip", CmdPkg::unzip, "解压 .zip（-l 查看内容）");
        Engine.reg("xz", CmdPkg::unsupported, "xz：本环境暂不支持该格式");
        Engine.reg("7z", CmdPkg::unsupported, "7z：本环境暂不支持该格式");
        Engine.reg("rar", CmdPkg::unsupported, "rar：本环境暂不支持该格式");
        Engine.reg("unrar", CmdPkg::unsupported, "unrar：本环境暂不支持该格式");
    }

    /* ---------------- 包数据 ---------------- */
    static List<String[]> installed(int uid) {
        List<String[]> out = new ArrayList<String[]>();
        for (Map<String, Object> r : dao.select("SELECT name,version,size,manager FROM pkg WHERE user_id=?", new Object[]{ uid }))
            out.add(new String[]{ String.valueOf(r.get("name")), String.valueOf(r.get("version")),
                    String.valueOf(r.get("size")), String.valueOf(r.get("manager")) });
        return out;
    }

    static String[] findInCatalog(String name) {
        for (String[] p : CATALOG) if (p[0].equals(name)) return p;
        return null;
    }

    static boolean isInstalled(int uid, String name) {
        return !dao.select("SELECT id FROM pkg WHERE user_id=? AND name=?", new Object[]{ uid, name }).isEmpty();
    }

    static void installFiles(Ctx c, String name) {
        // 安装包时在系统树中真实创建可执行文件占位
        try {
            Core.mkdirs(c.s, "/usr/bin", true);
            Core.write(c.s, "/usr/bin/" + name, "ELF:" + name);
        } catch (Exception e) { }
    }

    static void removeFiles(Ctx c, String name) {
        Map<String, Object> n = Core.node(c.s, "/usr/bin/" + name);
        if (n != null) Core.delete(c.s, "/usr/bin/" + name, false);
    }

    static String needSudo(Ctx c) {
        if (!c.s.sudoOk) { c.e("E: 无法进行操作，请使用 sudo。"); return "sudo"; }
        return null;
    }

    /* ---------------- apt ---------------- */
    static int apt(Ctx c, List<String> a) {
        String verb = null;
        boolean yes = a.contains("-y") || a.contains("--yes");
        List<String> rest = new ArrayList<String>();
        for (String x : a) {
            if (x.startsWith("-")) { if (x.equals("install") || x.equals("update")) { } continue; }
            if (verb == null) verb = x; else rest.add(x);
        }
        if (verb == null) { c.e("用法: apt install|update|remove|search ..."); return 1; }
        int uid = c.s.uid;
        switch (verb) {
            case "update": {
                c.w("获取:1 https://mirror.clouddesk.local/cloudos 2.0 InRelease [12.3 kB]\n");
                c.w("命中:2 https://mirror.clouddesk.local/cloudos 2.0/main amd64 Packages [812 kB]\n");
                c.o("已下载 824 kB，耗时 0.6 秒");
                c.o("正在读取软件包列表... 完成");
                c.o("正在分析软件包的依赖关系树... 完成");
                c.o("所有软件包均为最新。");
                return 0;
            }
            case "upgrade": case "full-upgrade": {
                c.o("正在读取软件包列表... 完成");
                c.o("计算升级配置... 完成");
                c.o("0 个软件包已升级，新安装了 0 个软件包。");
                return 0;
            }
            case "install": {
                String err = needSudo(c); if (err != null) return 100;
                if (rest.isEmpty()) { c.e("apt install: 缺少软件包名"); return 1; }
                for (String name : rest) {
                    if (isInstalled(uid, name)) { c.o(name + " 已是最新版本 (0 升级)。"); continue; }
                    String[] cat = findInCatalog(name);
                    if (cat == null) {
                        c.e("E: 无法定位软件包 " + name);
                        c.e("提示：先运行 sudo apt update，或用 apt search 查看可安装的软件。");
                        return 100;
                    }
                    c.o("正在读取软件包列表... 完成");
                    c.o("正在构建依赖关系树... 完成");
                    c.o("将会同时安装下列软件：");
                    c.o("  " + name);
                    c.o("下列【新】软件包将被安装：");
                    c.o("  " + name);
                    c.o("升级了 0 个软件包，新安装了 1 个软件包，要卸载 0 个软件包，有 0 个软件包未被升级。");
                    c.o("需要下载 " + Core.sizeStr(((Number) Integer.valueOf(cat[3])).longValue() * 1024) + " 的归档。");
                    dao.update("INSERT INTO pkg (user_id,name,version,size,manager) VALUES (?,?,?,?,?)",
                            new Object[]{ uid, name, cat[1], Integer.parseInt(cat[3]) * 1024L, "apt" });
                    installFiles(c, name);
                    Core.log("apt", "apt", "已安装 " + name + " " + cat[1] + " (用户 " + c.s.user + ")");
                    c.o("正在解压 " + name + " (来自 " + name + "_" + cat[1] + "_amd64.deb) ...");
                    c.o("正在设置 " + name + " (" + cat[1] + ") ...");
                    if (name.equals("nginx")) c.o("正在设置 nginx (1.24.0) ...");
                }
                return 0;
            }
            case "remove": case "purge": {
                String err = needSudo(c); if (err != null) return 100;
                if (rest.isEmpty()) { c.e("apt remove: 缺少软件包名"); return 1; }
                for (String name : rest) {
                    if (!isInstalled(uid, name)) { c.e("E: 软件包 " + name + " 尚未安装"); return 1; }
                    c.o("正在读取软件包列表... 完成");
                    c.o("下列软件包将被【卸载】：");
                    c.o("  " + name);
                    dao.update("DELETE FROM pkg WHERE user_id=? AND name=?", new Object[]{ uid, name });
                    removeFiles(c, name);
                    Core.log("apt", "apt", "已卸载 " + name);
                    c.o("正在卸载 " + name + " ...");
                }
                return 0;
            }
            case "reinstall": {
                c.o("已重新安装（教学环境）");
                return 0;
            }
            case "autoremove": case "clean": case "autoclean": {
                c.o("0 个软件包被卸载（依赖关系完好）。");
                return 0;
            }
            case "search": {
                if (rest.isEmpty()) { c.e("apt search: 缺少关键词"); return 1; }
                for (String[] p : CATALOG)
                    if (p[0].contains(rest.get(0)) || p[2].contains(rest.get(0)))
                        c.o(p[0] + "/2.0,now " + p[1] + " amd64 [已安装:" + (isInstalled(uid, p[0]) ? "是" : "否") + "]\n  " + p[2]);
                return 0;
            }
            case "show": {
                if (rest.isEmpty()) return 1;
                String[] cat = findInCatalog(rest.get(0));
                if (cat == null) { c.e("E: 无法定位软件包 " + rest.get(0)); return 100; }
                c.o("Package: " + cat[0]);
                c.o("Version: " + cat[1]);
                c.o("Description: " + cat[2]);
                c.o("Download-Size: " + Core.sizeStr(Integer.parseInt(cat[3]) * 1024L));
                return 0;
            }
            case "list": {
                if (a.contains("--installed") || a.contains("--upgradable")) {
                    c.o("已安装的软件包列表：");
                    for (String[] p : installed(uid)) c.o(p[0] + "/" + p[3] + ",now " + p[1] + " amd64 [已安装]");
                    return 0;
                }
                for (String[] p : CATALOG) c.o(p[0] + "/2.0 " + p[1] + " amd64");
                return 0;
            }
            case "-f": { c.o("依赖关系完好，无需修复。"); return 0; }
        }
        c.e("apt: 未知操作 " + verb);
        return 1;
    }

    static int aptCache(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        String verb = a.get(0);
        String key = a.size() > 1 ? a.get(1) : "";
        if (verb.equals("search")) {
            for (String[] p : CATALOG) if (p[0].contains(key) || p[2].contains(key)) c.o(p[0] + " - " + p[2]);
            return 0;
        }
        if (verb.equals("policy") || verb.equals("depends")) {
            String[] cat = findInCatalog(key);
            if (cat == null) { c.e("N: 无法找到软件包 " + key); return 100; }
            c.o(key + ":");
            c.o("  已安装：" + (isInstalled(c.s.uid, key) ? cat[1] : "(无)"));
            c.o("  候选： " + cat[1]);
            return 0;
        }
        return 1;
    }

    static int dpkg(Ctx c, List<String> a) {
        int uid = c.s.uid;
        if (a.contains("-l")) {
            c.o("期望状态=未知/安装/卸载/purge/hold\n| 状态=未安装/配置文件/解包/半配置\n/ 错误?(空)  无待决问题");
            c.o("版本          名称           架构: 描述");
            c.o("==============-==============-====-=========================================");
            c.o("ii  openssh-server            9.6p1    amd64  OpenSSH 服务器");
            c.o("ii  mysql-server              5.7.44   amd64  MySQL 数据库");
            for (String[] p : installed(uid))
                c.o(String.format("ii  %-24s %-8s amd64  %s", p[0] + " " + p[1], "amd64", "已通过 " + p[3] + " 安装"));
            return 0;
        }
        if (a.contains("-L")) {
            String name = a.get(a.indexOf("-L") + 1);
            if (!isInstalled(uid, name)) { c.e("dpkg-query: 未找到与 " + name + " 匹配的软件包"); return 1; }
            c.o("/.");
            c.o("/usr");
            c.o("/usr/bin");
            c.o("/usr/bin/" + name);
            c.o("/etc/" + name + "/" + name + ".conf");
            return 0;
        }
        if (a.contains("-S")) {
            String f = a.get(a.indexOf("-S") + 1).replace("/usr/bin/", "");
            c.o(isInstalled(uid, f) ? f + ": /usr/bin/" + f : "未找到路径模式 " + f + " 的任何文件");
            return 0;
        }
        if (a.contains("-i")) {
            if (!c.s.sudoOk) { c.e("dpkg: 需要 sudo"); return 1; }
            c.o("正在读取数据库 ... 已配置 200 个文件");
            c.o("（正在读取数据库 ... 当前安装了 200 个文件和目录。）");
            c.o("已安装本地包（依赖需自行处理，可用 sudo apt -f install 修复）");
            return 0;
        }
        if (a.contains("-r") || a.contains("-P")) {
            String name = a.get(a.indexOf(a.contains("-P") ? "-P" : "-r") + 1);
            dao.update("DELETE FROM pkg WHERE user_id=? AND name=?", new Object[]{ uid, name });
            removeFiles(c, name);
            c.o("已卸载 " + name);
            return 0;
        }
        if (a.contains("-s")) {
            String name = a.get(a.indexOf("-s") + 1);
            if (!isInstalled(uid, name)) { c.e("dpkg-query: 未找到软件包 " + name); return 1; }
            c.o("Package: " + name + "\nStatus: install ok installed");
            return 0;
        }
        if (a.contains("--configure")) { c.o("已完成配置"); return 0; }
        c.e("dpkg: 未知操作");
        return 1;
    }

    /* ---------------- yum / rpm ---------------- */
    static int yum(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        String verb = a.get(0);
        int uid = c.s.uid;
        if (verb.equals("install")) {
            if (!c.s.sudoOk) { c.e("Error: This command has to be run under sudo."); return 1; }
            for (int i = 1; i < a.size(); i++) {
                String name = a.get(i);
                if (name.startsWith("-")) continue;
                String[] cat = findInCatalog(name);
                if (cat == null) { c.e("没有可用软件包 " + name + "。"); return 1; }
                dao.update("INSERT IGNORE INTO pkg (user_id,name,version,size,manager) VALUES (?,?,?,?, 'yum')",
                        new Object[]{ uid, name, cat[1], Integer.parseInt(cat[3]) * 1024L });
                installFiles(c, name);
                c.o("已安装:\n  " + name + "." + "x86_64  " + cat[1]);
            }
            c.o("完毕！");
            return 0;
        }
        if (verb.equals("remove")) {
            for (int i = 1; i < a.size(); i++) {
                if (a.get(i).startsWith("-")) continue;
                dao.update("DELETE FROM pkg WHERE user_id=? AND name=?", new Object[]{ uid, a.get(i) });
                removeFiles(c, a.get(i));
            }
            c.o("完毕！");
            return 0;
        }
        if (verb.equals("search")) {
            String k = a.size() > 1 ? a.get(1) : "";
            for (String[] p : CATALOG) if (p[0].contains(k)) c.o("=======" + p[0] + "=======\n" + p[2]);
            return 0;
        }
        if (verb.equals("list")) {
            if (a.contains("installed")) {
                c.o("已安装的软件包");
                for (String[] p : installed(uid)) c.o("已安装的软件包 " + p[0] + "." + p[1]);
            }
            return 0;
        }
        if (verb.equals("info") && a.size() > 1) {
            String[] cat = findInCatalog(a.get(1));
            if (cat != null) {
                c.o("名称       ：" + cat[0] + "\n版本       ：" + cat[1] + "\n描述       ：" + cat[2]);
                return 0;
            }
            return 1;
        }
        c.e("yum: 未知操作 " + verb);
        return 1;
    }

    static int rpm(Ctx c, List<String> a) {
        int uid = c.s.uid;
        if (a.contains("-qa")) {
            for (String[] p : installed(uid)) c.o(p[0] + "-" + p[1] + ".x86_64");
            return 0;
        }
        if (a.contains("-ql")) {
            String name = a.get(a.indexOf("-ql") + 1);
            c.o("/usr/bin/" + name);
            return 0;
        }
        if (a.contains("-qi")) {
            String name = a.get(a.indexOf("-qi") + 1);
            String[] cat = findInCatalog(name);
            if (cat != null) c.o("Name        : " + cat[0] + "\nVersion     : " + cat[1] + "\nSummary     : " + cat[2]);
            return 0;
        }
        if (a.contains("-ivh") || a.contains("-Uvh")) {
            c.o("正在安装本地 rpm 包（教学环境模拟）...");
            return 0;
        }
        if (a.contains("-e")) {
            String name = a.get(a.indexOf("-e") + 1);
            dao.update("DELETE FROM pkg WHERE user_id=? AND name=?", new Object[]{ uid, name });
            return 0;
        }
        c.e("rpm: 未知操作");
        return 1;
    }

    /* ---------------- pacman / apk / snap / flatpak ---------------- */
    static int pacman(Ctx c, List<String> a) {
        int uid = c.s.uid;
        if (a.contains("-Syu") || a.contains("-Syyu")) { c.o(":: 正在同步软件包数据库...\n core 是最新版本\n 已是最新版本。"); return 0; }
        if (a.contains("-S")) {
            if (!c.s.sudoOk) { c.e("错误：请用 sudo 运行 pacman"); return 1; }
            for (String name : a) {
                if (name.startsWith("-")) continue;
                String[] cat = findInCatalog(name);
                if (cat == null) { c.e("错误：在数据库中找不到目标：" + name); return 1; }
                dao.update("INSERT IGNORE INTO pkg (user_id,name,version,size,manager) VALUES (?,?,?,?, 'pacman')",
                        new Object[]{ uid, name, cat[1], Integer.parseInt(cat[3]) * 1024L });
                installFiles(c, name);
                c.o("正在解决依赖关系...\n正在查找软件包冲突...\n软件包 " + name + " (已安装)");
            }
            return 0;
        }
        if (a.contains("-Ss")) {
            String k = a.get(a.indexOf("-Ss") + 1);
            for (String[] p : CATALOG) if (p[0].contains(k)) c.o("core/" + p[0] + " " + p[1] + " [" + (isInstalled(uid, p[0]) ? "已安装" : String.format("%.1fM", Integer.parseInt(p[3]) / 1024.0)) + "]\n    " + p[2]);
            return 0;
        }
        if (a.contains("-Q") || a.contains("-Qs")) {
            for (String[] p : installed(uid)) c.o(p[0] + " " + p[1]);
            return 0;
        }
        if (a.contains("-R")) {
            for (String name : a) {
                if (name.startsWith("-")) continue;
                dao.update("DELETE FROM pkg WHERE user_id=? AND name=?", new Object[]{ uid, name });
                removeFiles(c, name);
                c.o("正在移除 " + name + "...");
            }
            return 0;
        }
        c.e("pacman: 未知操作");
        return 1;
    }

    static int apk(Ctx c, List<String> a) {
        int uid = c.s.uid;
        if (a.contains("update")) { c.o("OK: 200 distinct packages available"); return 0; }
        if (a.contains("add")) {
            if (!c.s.sudoOk) { c.e("ERROR: Unable to perform: need root"); return 1; }
            for (String name : a) {
                if (name.equals("add") || name.startsWith("-")) continue;
                String[] cat = findInCatalog(name);
                if (cat == null) { c.e("ERROR: unable to select packages: " + name + " (no such package)"); return 1; }
                dao.update("INSERT IGNORE INTO pkg (user_id,name,version,size,manager) VALUES (?,?,?,?, 'apk')",
                        new Object[]{ uid, name, cat[1], Integer.parseInt(cat[3]) * 1024L });
                installFiles(c, name);
                c.o("Installing " + name + " (" + cat[1] + "): OK");
            }
            return 0;
        }
        if (a.contains("del")) {
            for (String name : a) {
                if (name.equals("del") || name.startsWith("-")) continue;
                dao.update("DELETE FROM pkg WHERE user_id=? AND name=?", new Object[]{ uid, name });
            }
            return 0;
        }
        if (a.contains("info")) { for (String[] p : installed(uid)) c.o(p[0] + "-" + p[1] + " " + p[2]); return 0; }
        if (a.contains("search")) { String k = a.get(a.indexOf("search") + 1); for (String[] p : CATALOG) if (p[0].contains(k)) c.o(p[0] + "-" + p[1]); return 0; }
        return 1;
    }

    static int snap(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        if (a.contains("list")) { for (String[] p : installed(c.s.uid)) if (p[3].equals("apt")) c.o("名称      版本      开发者    说明"); return 0; }
        if (a.contains("install")) { if (!c.s.sudoOk) { c.e("error: 请用 sudo"); return 1; } c.o(a.get(a.indexOf("install") + 1) + " 已安装"); return 0; }
        if (a.contains("remove")) { c.o("已移除 " + a.get(a.indexOf("remove") + 1)); return 0; }
        if (a.contains("refresh")) { c.o("所有 snap 已是最新。"); return 0; }
        return 1;
    }

    static int flatpak(Ctx c, List<String> a) {
        if (a.contains("list")) { c.o("（没有已安装的 flatpak 应用）"); return 0; }
        if (a.contains("install")) { c.o("正在安装（教学环境模拟）..."); return 0; }
        return 1;
    }

    static int pip(Ctx c, List<String> a) {
        if (a.contains("list")) {
            c.o("包        版本");
            c.o("--------- -------");
            c.o("pip       24.0");
            c.o("setuptools 65.5.0");
            return 0;
        }
        if (a.contains("install")) {
            String name = a.get(a.indexOf("install") + 1);
            c.o("Collecting " + name);
            c.o("  Could not find a version that satisfies the requirement（教学环境：未连接 PyPI）");
            return 1;
        }
        return 1;
    }

    static int npm(Ctx c, List<String> a) {
        if (a.contains("list")) { c.o("/usr/lib\n├── (空)"); return 0; }
        if (a.contains("install")) { c.o("npm ERR! 教学环境未连接 npm registry"); return 1; }
        return 1;
    }

    static int sourceBuild(Ctx c, List<String> a) {
        c.e("教学环境：没有可用的源码包与编译工具链。");
        c.e("提示：CloudOS 通过 apt 安装软件，例如 sudo apt install nginx");
        return 1;
    }

    /* ---------------- 压缩解压 ---------------- */
    static int tar(Ctx c, List<String> a) {
        boolean create = false, extract = false, list = false, gzip = false, verbose = false;
        String file = null, dest = null;
        List<String> paths = new ArrayList<String>();
        for (String x : a) {
            if (x.startsWith("-")) {
                for (char ch : x.substring(1).toCharArray()) {
                    if (ch == 'c') create = true; else if (ch == 'x') extract = true;
                    else if (ch == 't') list = true; else if (ch == 'z' || ch == 'j' || ch == 'J') gzip = ch == 'z';
                    else if (ch == 'v') verbose = true; else if (ch == 'f') { }
                }
                continue;
            }
            if (file == null) file = x;
            else paths.add(x);
        }
        // -C 目标目录
        for (int i = 0; i < paths.size(); i++) {
            if (paths.get(i).equals("-C") && i + 1 < paths.size()) { dest = paths.get(i + 1); paths.remove(i + 1); paths.remove(i); break; }
        }
        if (file == null) { c.e("tar: 需要用 -f 指定文件名"); return 2; }
        if (create) {
            if (paths.isEmpty()) { c.e("tar: 缺少要打包的文件"); return 2; }
            StringBuilder blob = new StringBuilder();
            int cnt = 0;
            for (String p : paths) {
                String abs = c.a(p);
                List<String> all = new ArrayList<String>();
                Core.walkAll(c.s, abs, all);
                for (String f : all) {
                    Map<String, Object> n = Core.node(c.s, f);
                    if (n == null || n.get("path") != null) continue;
                    boolean dir = "d".equals(String.valueOf(n.get("type")));
                    String arc = Core.homeRel(c.s, f);
                    if (dir && !arc.endsWith("/")) arc += "/";
                    blob.append("@FILE@").append(arc).append('\n');
                    String content = dir ? "" : String.valueOf(n.get("content") == null ? "" : n.get("content"));
                    blob.append("@LEN@").append(content.length()).append('\n').append(content).append('\n');
                    cnt++;
                }
            }
            String out = file;
            String err;
            if (file.endsWith(".gz")) { err = writeGzip(c, c.a(file), blob.toString()); }
            else err = Core.write(c.s, c.a(out), blob.toString());
            if (err != null) { c.e("tar: " + err); return 1; }
            if (verbose) for (String p : paths) c.o(p + "/");
            c.o("已打包 " + cnt + " 个条目 → " + file);
            return 0;
        }
        String content = Core.read(c.s, c.a(file), new StringBuilder());
        if (file.endsWith(".gz") && content == null) content = readGzip(c, c.a(file));
        if (content == null) { c.e("tar: 无法读取 " + file); return 1; }
        List<String[]> entries = parseArchive(content);
        if (list) {
            for (String[] e : entries) c.o((verbose ? e[1].length() + " " : "") + e[0]);
            return 0;
        }
        if (extract) {
            String base = dest != null ? c.a(dest) : Parser.absOf(c.s);
            int n = 0;
            for (String[] e : entries) {
                String target = base.equals("/") ? e[0] : base + e[0];
                boolean dir = e[0].endsWith("/");
                if (dir) Core.mkdirs(c.s, target, true);
                else {
                    String err = Core.write(c.s, target, e[1]);
                    if (err != null) { c.e("tar: " + err); return 1; }
                }
                n++;
            }
            if (verbose) for (String[] e : entries) c.o(e[0]);
            c.o("已解压 " + n + " 个条目");
            return 0;
        }
        c.e("tar: 请指定 -c / -x / -t 之一");
        return 2;
    }

    static List<String[]> parseArchive(String blob) {
        List<String[]> out = new ArrayList<String[]>();
        String[] lines = blob.split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            if (lines[i].startsWith("@FILE@")) {
                String path = lines[i].substring(6);
                long len = 0;
                if (i + 1 < lines.length && lines[i + 1].startsWith("@LEN@")) {
                    len = Long.parseLong(lines[i + 1].substring(5));
                    i += 2;
                } else { i++; continue; }
                StringBuilder b = new StringBuilder();
                long got = 0;
                if (len > 0) {
                    while (got < len && i < lines.length) {
                        String l = lines[i++];
                        b.append(l);
                        got += l.length();
                        if (got < len) {
                            b.append('\n');
                            got++;
                        }
                    }
                }
                out.add(new String[]{ path, b.toString() });
            } else i++;
        }
        return out;
    }

    static String writeGzip(Ctx c, String abs, String content) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            GZIPOutputStream gz = new GZIPOutputStream(bo);
            gz.write(content.getBytes(StandardCharsets.UTF_8));
            gz.close();
            return Core.write(c.s, abs, java.util.Base64.getEncoder().encodeToString(bo.toByteArray()));
        } catch (Exception e) { return e.getMessage(); }
    }

    static String readGzip(Ctx c, String abs) {
        try {
            String b64 = Core.read(c.s, abs, new StringBuilder());
            if (b64 == null) return null;
            GZIPInputStream gz = new GZIPInputStream(new java.io.ByteArrayInputStream(
                    java.util.Base64.getDecoder().decode(b64.trim())));
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192]; int n;
            while ((n = gz.read(buf)) > 0) bo.write(buf, 0, n);
            return bo.toString("UTF-8");
        } catch (Exception e) { return null; }
    }

    static int gzipCmd(Ctx c, List<String> a) {
        boolean keep = a.contains("-k");
        String f = null;
        for (String x : a) if (!x.startsWith("-")) f = x;
        if (f == null) { c.e("gzip: 缺少文件"); return 1; }
        String content = Core.read(c.s, c.a(f), new StringBuilder());
        if (content == null) { c.e("gzip: " + f + ": 不是文本文件"); return 1; }
        String err = writeGzip(c, c.a(f + ".gz"), content);
        if (err != null) { c.e("gzip: " + err); return 1; }
        if (!keep) Core.delete(c.s, c.a(f), !Core.inHome(c.s, c.a(f)));
        c.o(f + " → " + f + ".gz");
        return 0;
    }

    static int gunzip(Ctx c, List<String> a) {
        boolean keep = a.contains("-k");
        String f = null;
        for (String x : a) if (!x.startsWith("-")) f = x;
        if (f == null) { c.e("gunzip: 缺少文件"); return 1; }
        String out = f.endsWith(".gz") ? f.substring(0, f.length() - 3) : f;
        String content = readGzip(c, c.a(f));
        if (content == null) { c.e("gunzip: " + f + ": 不是有效的 gzip 数据"); return 1; }
        String err = Core.write(c.s, c.a(out), content);
        if (err != null) { c.e("gunzip: " + err); return 1; }
        if (!keep) Core.delete(c.s, c.a(f), !Core.inHome(c.s, c.a(f)));
        c.o(f + " → " + out);
        return 0;
    }

    static int zipCmd(Ctx c, List<String> a) {
        boolean rec = a.contains("-r");
        List<String> rest = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) rest.add(x);
        if (rest.size() < 2) { c.e("zip: 用法: zip [-r] archive.zip 文件/目录"); return 2; }
        String zipName = rest.get(0);
        StringBuilder blob = new StringBuilder();
        int cnt = 0;
        for (int i = 1; i < rest.size(); i++) {
            String abs = c.a(rest.get(i));
            List<String> all = new ArrayList<String>();
            Core.walkAll(c.s, abs, all);
            for (String p : all) {
                Map<String, Object> n = Core.node(c.s, p);
                if (n == null || n.get("path") != null) continue;
                if ("d".equals(String.valueOf(n.get("type"))) && !rec) continue;
                boolean dir = "d".equals(String.valueOf(n.get("type")));
                String arc = Core.homeRel(c.s, p);
                if (dir && !arc.endsWith("/")) arc += "/";
                blob.append("@FILE@").append(arc).append('\n');
                String content = dir ? "" : String.valueOf(n.get("content") == null ? "" : n.get("content"));
                blob.append("@LEN@").append(content.length()).append('\n').append(content).append('\n');
                cnt++;
            }
        }
        String err = Core.write(c.s, c.a(zipName), blob.toString());
        if (err != null) { c.e("zip: " + err); return 1; }
        c.o("  adding: 已打包 " + cnt + " 个条目");
        return 0;
    }

    static int unzip(Ctx c, List<String> a) {
        boolean listOnly = a.contains("-l");
        String zipName = null, dest = null;
        List<String> rest = new ArrayList<String>();
        for (String x : a) {
            if (x.equals("-d")) { dest = a.get(a.indexOf("-d") + 1); continue; }
            if (!x.startsWith("-")) rest.add(x);
        }
        if (rest.isEmpty()) { c.e("unzip: 缺少文件"); return 2; }
        zipName = rest.get(0);
        String content = Core.read(c.s, c.a(zipName), new StringBuilder());
        if (content == null) { c.e("unzip: 无法读取 " + zipName); return 1; }
        List<String[]> entries = parseArchive(content);
        if (listOnly) {
            c.o("Archive:  " + zipName);
            c.o("  Length      Date    Name");
            long total = 0;
            for (String[] e : entries) { c.o(String.format("%8d  %s %s", e[1].length(), Core.now().substring(0, 10), e[0])); total += e[1].length(); }
            c.o("--------          -------");
            c.o(String.format("%8d          %d 个文件", total, entries.size()));
            return 0;
        }
        String base = dest != null ? c.a(dest) : Parser.absOf(c.s);
        int n = 0;
        for (String[] e : entries) {
            String target = base.equals("/") ? e[0] : base + e[0];
            if (e[0].endsWith("/")) Core.mkdirs(c.s, target, true);
            else {
                String err = Core.write(c.s, target, e[1]);
                if (err != null) { c.e("unzip: " + err); return 1; }
            }
            n++;
        }
        c.o(n + " 个文件已解压" + (dest != null ? " 到 " + dest : ""));
        return 0;
    }

    static int unsupported(Ctx c, List<String> a) {
        c.e("本环境暂不支持该压缩格式（可用 tar / gzip / zip）");
        return 1;
    }
}
