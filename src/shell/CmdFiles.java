package shell;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import dao.BaseDao;
import shell.Engine.Ctx;

/** 文件与目录命令 */
public class CmdFiles {

    static BaseDao dao = Core.dao;

    public static void init() {
        Engine.reg("ls", CmdFiles::ls, "列出目录内容 (-l -a -lh -lt -ltr -R -d -1)");
        Engine.reg("cp", CmdFiles::cp, "复制文件/目录 (-r -v)");
        Engine.reg("mv", CmdFiles::mv, "移动/重命名");
        Engine.reg("rm", CmdFiles::rm, "删除 (-r -f -i)");
        Engine.reg("mkdir", CmdFiles::mkdir, "创建目录 (-p -v)");
        Engine.reg("rmdir", CmdFiles::rmdir, "删除空目录");
        Engine.reg("touch", CmdFiles::touch, "创建空文件/更新时间戳");
        Engine.reg("cat", CmdFiles::cat, "显示文件内容 (-n) 或合并");
        Engine.reg("tac", CmdFiles::tac, "倒序显示文件");
        Engine.reg("head", CmdFiles::head, "显示文件前 N 行 (-n)");
        Engine.reg("tail", CmdFiles::tail, "显示文件末尾 N 行 (-n)（-f 由终端轮询）");
        Engine.reg("wc", CmdFiles::wc, "统计 行 词 字节");
        Engine.reg("nl", CmdFiles::nl, "带行号输出");
        Engine.reg("ln", CmdFiles::ln, "ln -s 目标 链接名 创建软链接");
        Engine.reg("unlink", CmdFiles::unlink, "删除链接/文件");
        Engine.reg("readlink", CmdFiles::readlink, "查看软链接指向");
        Engine.reg("tree", CmdFiles::tree, "树状显示目录 (-L N)");
        Engine.reg("file", CmdFiles::file, "显示文件类型");
        Engine.reg("stat", CmdFiles::stat, "文件详细属性");
        Engine.reg("du", CmdFiles::du, "统计大小 (-sh -ah --max-depth)");
        Engine.reg("df", CmdFiles::df, "磁盘空间 (-h -i)");
        Engine.reg("find", CmdFiles::find, "按名称/类型/大小/时间查找 (-delete 支持删除)");
        Engine.reg("locate", CmdFiles::locate, "从索引查找（先 updatedb）");
        Engine.reg("updatedb", CmdFiles::updatedb, "建立文件索引");
        Engine.reg("less", CmdFiles::less, "分页查看（终端内直接输出全文）");
        Engine.reg("more", CmdFiles::less, "分页查看");
        Engine.reg("chmod", CmdFiles::chmod, "chmod 755 文件 / chmod +x / -R");
        Engine.reg("chown", CmdFiles::chown, "chown 用户[:组] 文件 (-R)");
        Engine.reg("chgrp", CmdFiles::chgrp, "修改属组");
    }

    static boolean isDir(Map<String, Object> n) { return n != null && "d".equals(String.valueOf(n.get("type"))); }

    static String linkDisplay(Map<String, Object> n) {
        return n.get("link_target") == null ? null : String.valueOf(n.get("link_target"));
    }

    /* ---------------- ls ---------------- */
    static int ls(Ctx c, List<String> a) {
        boolean l = false, all = false, human = false, tsort = false, rev = false, rec = false, dirOnly = false, one = false, inode = false;
        List<String> targets = new ArrayList<String>();
        for (String x : a) {
            if (x.startsWith("-") && x.length() > 1) {
                String f = x.substring(1);
                l |= f.contains("l"); all |= f.contains("a") || f.contains("A");
                human |= f.contains("h"); tsort |= f.contains("t"); rev |= f.contains("r");
                rec |= f.contains("R"); dirOnly |= f.contains("d"); one |= f.contains("1"); inode |= f.contains("i");
                continue;
            }
            targets.add(x);
        }
        if (targets.isEmpty()) targets.add(".");

        boolean[] flags = { l, all, human, tsort, rev, rec, dirOnly, one, inode };
        int rc = 0;
        /* 多目标：逐个输出；目标多于一个且不是 -l 时，先打印 "名字:" 分组头 */
        boolean showHeader = targets.size() > 1;
        for (int ti = 0; ti < targets.size(); ti++) {
            String target = targets.get(ti);
            if (showHeader) {
                if (ti > 0) c.w("\n");
                c.o(target + ":");
            }
            if (lsOne(c, target, flags) != 0) rc = 2;
        }
        return rc;
    }

    /** 处理单个 ls 目标；返回 0 成功，非 0 表示该目标出错 */
    private static int lsOne(Ctx c, String target, boolean[] flags) {
        boolean l = flags[0], all = flags[1], human = flags[2], tsort = flags[3], rev = flags[4];
        boolean rec = flags[5], dirOnly = flags[6], one = flags[7], inode = flags[8];

        String abs = c.a(target);
        Map<String, Object> n = Core.node(c.s, abs);
        if (n == null) { c.e("ls: 无法访问 '" + target + "': 没有那个文件或目录"); return 2; }
        if (isDir(n) && !Core.canList(c.s, abs)) { c.e("ls: 无法访问 '" + target + "': 权限不够"); return 2; }
        if (!isDir(n)) {
            if (l) {
                SimpleDateFormat fmt2 = new SimpleDateFormat("M月 d HH:mm");
                long sz = ((Number) n.get("fsize")).longValue();
                String size = human ? Core.sizeStr(sz) : String.valueOf(sz);
                String link = linkDisplay(n);
                c.o(String.format("%s 1 %-8s %-8s %8s %s %s", Core.permStr(n), c.s.user, c.s.user,
                        size, n.get("created_at") == null ? "" : fmt2.format(new java.util.Date()),
                        String.valueOf(n.get("name")) + (link != null ? " -> " + link : "")));
            } else {
                c.o(inode ? String.valueOf(n.get("id")) + " " : "" + target);
            }
            return 0;
        }
        if (dirOnly) {
            /* ls -ld 目录：和 -l 一样输出目录本体的长格式 */
            if (l) {
                SimpleDateFormat fmtD = new SimpleDateFormat("M月 d HH:mm");
                long szD = ((Number) n.get("fsize")).longValue();
                String sizeD = human ? Core.sizeStr(szD) : String.valueOf(szD);
                String linkD = linkDisplay(n);
                c.o(String.format("%s 1 %-8s %-8s %8s %s %s", Core.permStr(n), c.s.user, c.s.user,
                        sizeD, n.get("created_at") == null ? "" : fmtD.format(new java.util.Date()),
                        target + (linkD != null ? " -> " + linkD : "")));
            } else {
                c.o(inode ? String.valueOf(n.get("id")) + " " : "" + target);
            }
            return 0;
        }
        List<Map<String, Object>> kids = Core.kids(c.s, abs);
        if (!all) {
            List<Map<String, Object>> f2 = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> k : kids) if (!String.valueOf(k.get("name")).startsWith(".")) f2.add(k);
            kids = f2;
        }
        if (tsort) {
            Collections.sort(kids, Comparator.comparing((Map<String, Object> k) -> String.valueOf(k.get("created_at"))).reversed());
        } else {
            Collections.sort(kids, Comparator.comparing(k -> String.valueOf(k.get("name")).toLowerCase()));
        }
        if (rev) Collections.reverse(kids);
        if (l) {
            long total = 0;
            for (Map<String, Object> k : kids) total += ((Number) k.get("fsize")).longValue();
            c.o("总计 " + (total / 1024 + 1));
            SimpleDateFormat fmt = new SimpleDateFormat("M月 d HH:mm");
            for (Map<String, Object> k : kids) {
                String perm = Core.permStr(k);
                String link = linkDisplay(k);
                long sz = isDir(k) ? 4096 : ((Number) k.get("fsize")).longValue();
                String size = human ? Core.sizeStr(sz) : String.valueOf(sz);
                String when = k.get("created_at") == null ? "" : fmt.format(new java.util.Date());
                c.o(String.format("%s 1 %-8s %-8s %8s %s %s", perm, c.s.user, c.s.user, size,
                        when, String.valueOf(k.get("name")) + (link != null ? " -> " + link : "")));
            }
        } else {
            StringBuilder b = new StringBuilder();
            for (Map<String, Object> k : kids) {
                String name = String.valueOf(k.get("name"));
                boolean dir = isDir(k);
                if (one) c.o(name + (dir && !l ? "/" : ""));
                else b.append(name).append(dir ? "/" : "  ");
            }
            if (!one && b.length() > 0) c.w(b + "\n");
        }
        if (rec && isDir(n)) {
            for (Map<String, Object> k : kids) {
                if (!isDir(k) || linkDisplay(k) != null) continue;
                String sub = Core.joinPath(abs, String.valueOf(k.get("name")));
                c.w("\n" + sub + ":\n");
                List<String> subArgs = new ArrayList<String>();
                subArgs.add("ls");
                subArgs.add(Core.homeRel(c.s, sub));
                ls(c, subArgs);
            }
        }
        return 0;
    }
    /* ---------------- mkdir / rmdir / touch ---------------- */
    static int mkdir(Ctx c, List<String> a) {
        boolean p = false, v = false;
        List<String> dirs = new ArrayList<String>();
        for (String x : a) {
            if (x.startsWith("-")) { p |= x.contains("p"); v |= x.contains("v"); continue; }
            dirs.add(x);
        }
        if (dirs.isEmpty()) { c.e("mkdir: 缺少操作数"); return 1; }
        int rc = 0;
        for (String d : dirs) {
            String abs = c.a(d);
            String err = Core.mkdirs(c.s, abs, p);
            if (err != null) { c.e("mkdir: 无法创建目录 '" + d + "': " + err); rc = 1; }
            else if (v) c.o("已创建目录 '" + d + "'");
        }
        return rc;
    }

    static int rmdir(Ctx c, List<String> a) {
        int rc = 0;
        for (String d : a) {
            String abs = c.a(d);
            Map<String, Object> n = Core.node(c.s, abs);
            if (n == null || !isDir(n)) { c.e("rmdir: " + d + ": 不是目录"); rc = 1; continue; }
            if (!Core.kids(c.s, abs).isEmpty()) { c.e("rmdir: " + d + ": 目录非空"); rc = 1; continue; }
            String err = Core.delete(c.s, abs, !Core.inHome(c.s, abs));
            if (err != null) { c.e("rmdir: " + err); rc = 1; }
        }
        return rc;
    }

    static int touch(Ctx c, List<String> a) {
        int rc = 0;
        for (String f : a) {
            if (f.startsWith("-")) continue;
            String abs = c.a(f);
            if (Core.node(c.s, abs) == null) {
                String err = Core.write(c.s, abs, "");
                if (err != null) { c.e("touch: 无法创建 '" + f + "': " + err); rc = 1; }
            }
        }
        return rc;
    }

    /* ---------------- cat / tac / head / tail / wc / nl ---------------- */
    static String load(Ctx c, String target, int[] rc) {
        String abs = c.a(target);
        StringBuilder bin = new StringBuilder();
        String content = Core.read(c.s, abs, bin);
        if (content == null && bin.length() == 0 && Core.node(c.s, abs) == null) {
            c.e("cat: " + target + ": 没有那个文件或目录");
            rc[0] = 1;
            return null;
        }
        /* 通用读权限：属主看 u 位、其他看 o 位（sudo/root 放行） */
        if (!Core.canRead(c.s, abs)) {
            c.e("cat: " + target + ": 权限不够（请用 sudo）");
            rc[0] = 1;
            return null;
        }
        if (content == null && bin.length() > 0) { c.e("cat: " + target + ": 二进制文件（用 file 查看类型）"); rc[0] = 1; return null; }
        return content == null ? "" : content;
    }

    static int cat(Ctx c, List<String> a) {
        boolean num = false;
        List<String> files = new ArrayList<String>();
        for (String x : a) {
            if (x.equals("-n") || x.equals("-b")) { num = true; continue; }
            files.add(x);
        }
        int[] rc = { 0 };
        if (files.isEmpty()) {
            if (c.stdin.isEmpty()) return 0;
            emit(c, c.stdin, num);
            return 0;
        }
        StringBuilder all = new StringBuilder();
        for (String f : files) {
            String t = load(c, f, rc);
            if (t == null) continue;
            all.append(t);
            if (!t.endsWith("\n") && files.size() > 1) all.append("\n");
        }
        emit(c, all.toString(), num);
        return rc[0];
    }

    static void emit(Ctx c, String text, boolean num) {
        if (!num) { c.w(text.endsWith("\n") || text.isEmpty() ? text : text + "\n"); return; }
        String[] lines = text.replace("\r\n", "\n").split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (i == lines.length - 1 && lines[i].isEmpty()) break;
            c.w(String.format("%6d\t%s%n", i + 1, lines[i]));
        }
    }

    static int tac(Ctx c, List<String> a) {
        int[] rc = { 0 };
        String t = a.isEmpty() ? c.stdin : load(c, a.get(0), rc);
        if (t == null) return rc[0];
        List<String> lines = new ArrayList<String>(java.util.Arrays.asList(t.replace("\r\n", "\n").split("\n")));
        Collections.reverse(lines);
        c.w(String.join("\n", lines) + "\n");
        return 0;
    }

    static int head(Ctx c, List<String> a) {
        int n = 10;
        String f = null;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-n") && i + 1 < a.size()) { n = Integer.parseInt(a.get(++i)); continue; }
            if (a.get(i).startsWith("-n") && a.get(i).length() > 2) { n = Integer.parseInt(a.get(i).substring(2)); continue; }
            if (a.get(i).startsWith("-")) continue;
            f = a.get(i);
        }
        int[] rc = { 0 };
        String t = f == null ? c.stdin : load(c, f, rc);
        if (t == null) return rc[0];
        String[] lines = t.replace("\r\n", "\n").split("\n", -1);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < Math.min(n, lines.length); i++) b.append(lines[i]).append('\n');
        c.w(b.toString());
        return 0;
    }

    static int tail(Ctx c, List<String> a) {
        if (a.contains("-f")) {
            c.e("tail: -f 模式由终端界面轮询实现，请直接使用 tail -n 查看");
            return 0;
        }
        int n = 10, from = -1;
        String f = null;
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.equals("-n") && i + 1 < a.size()) { n = Integer.parseInt(a.get(++i)); continue; }
            if (x.matches("-n\\+\\d+")) { from = Integer.parseInt(x.substring(3)); continue; }
            if (x.startsWith("-n")) { n = Integer.parseInt(x.substring(2)); continue; }
            if (x.matches("\\+\\d+")) { from = Integer.parseInt(x.substring(1)); continue; }
            if (x.startsWith("-")) continue;
            f = x;
        }
        int[] rc = { 0 };
        String t = f == null ? c.stdin : load(c, f, rc);
        if (t == null) return rc[0];
        String norm = t.replace("\r\n", "\n");
        while (norm.endsWith("\n")) norm = norm.substring(0, norm.length() - 1);
        String[] lines = norm.isEmpty() ? new String[0] : norm.split("\n", -1);
        int len = lines.length;
        int start = from > 0 ? Math.min(from - 1, len) : Math.max(0, len - n);
        StringBuilder b = new StringBuilder();
        for (int i = start; i < len; i++) b.append(lines[i]).append('\n');
        c.w(b.toString());
        return 0;
    }

    static int wc(Ctx c, List<String> a) {
        boolean L = a.contains("-l"), W = a.contains("-w"), Cc = a.contains("-c");
        String f = null;
        for (String x : a) if (!x.startsWith("-")) f = x;
        int[] rc = { 0 };
        String t = f == null ? c.stdin : load(c, f, rc);
        if (t == null) return rc[0];
        String norm = t.replace("\r\n", "\n");
        long lines = norm.isEmpty() ? 0 : norm.split("\n", -1).length - (norm.endsWith("\n") ? 1 : 0);
        long words = norm.trim().isEmpty() ? 0 : norm.trim().split("\\s+").length;
        long bytes = norm.getBytes().length;
        if (!L && !W && !Cc) c.o(String.format("%7d %7d %7d %s", lines, words, bytes, f == null ? "" : f));
        else {
            StringBuilder b = new StringBuilder();
            if (L) b.append(String.format("%7d ", lines));
            if (W) b.append(String.format("%7d ", words));
            if (Cc) b.append(String.format("%7d ", bytes));
            b.append(f == null ? "" : f);
            c.o(b.toString().trim());
        }
        return 0;
    }

    static int nl(Ctx c, List<String> a) {
        String f = null;
        for (String x : a) if (!x.startsWith("-")) f = x;
        int[] rc = { 0 };
        String t = f == null ? c.stdin : load(c, f, rc);
        if (t == null) return rc[0];
        emit(c, t, true);
        return 0;
    }

    /* ---------------- 链接 ---------------- */
    static int ln(Ctx c, List<String> a) {
        boolean sym = a.contains("-s") || a.contains("-sf");
        List<String> rest = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) rest.add(x);
        if (rest.size() < 2) { c.e("ln: 缺少操作数"); return 1; }
        String targetAbs = c.a(rest.get(0));
        if (Core.node(c.s, targetAbs) == null) { c.e("ln: 无法访问 '" + rest.get(0) + "': 没有那个文件或目录"); return 1; }
        String linkAbs = c.a(rest.get(1));
        if (!sym) { c.e("ln: 本环境仅支持软链接（ln -s）"); return 1; }
        Map<String, Object> p = Core.node(c.s, Core.parentOf(linkAbs));
        if (p == null || !isDir(p)) { c.e("ln: 目标目录不存在"); return 1; }
        int treeUid = Core.inHome(c.s, linkAbs) ? c.s.uid : 0;
        int pid = ((Number) p.get("id")).intValue();
        String name = Core.baseName(linkAbs);
        dao.update("INSERT INTO fsnode (user_id,parent_id,name,type,content,fsize,deleted,perms,link_target) VALUES (?,?,?,'f','',0,'n','777',?)",
                new Object[]{ treeUid, pid, name, targetAbs });
        return 0;
    }

    static int unlink(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("unlink: 缺少操作数"); return 1; }
        String abs = c.a(a.get(0));
        Map<String, Object> n = Core.node(c.s, abs);
        if (n == null) { c.e("unlink: " + a.get(0) + ": 没有那个文件"); return 1; }
        String err = Core.delete(c.s, abs, !Core.inHome(c.s, abs));
        if (err != null) { c.e("unlink: " + err); return 1; }
        return 0;
    }

    static int readlink(Ctx c, List<String> a) {
        boolean canonical = a.contains("-f");
        String arg = null;
        for (String x : a) if (!x.startsWith("-")) arg = x;
        if (arg == null) { c.e("readlink: 缺少操作数"); return 1; }
        String abs = c.a(arg);
        Map<String, Object> n = Core.node(c.s, abs);
        if (n == null) { c.e("readlink: " + arg + ": 无效参数"); return 1; }
        String lt = linkDisplay(n);
        if (lt == null) { c.e("readlink: " + arg + ": 无效的软链接"); return 1; }
        c.o(canonical ? Core.abs(c.s, lt) : lt);
        return 0;
    }

    /* ---------------- cp / mv / rm ---------------- */
    static int cp(Ctx c, List<String> a) {
        boolean rec = false, verbose = false;
        List<String> rest = new ArrayList<String>();
        for (String x : a) {
            if (x.startsWith("-")) { rec |= x.contains("r") || x.contains("a") || x.contains("R"); verbose |= x.contains("v"); continue; }
            rest.add(x);
        }
        if (rest.size() < 2) { c.e("cp: 缺少目标文件操作数"); return 1; }
        String dst = rest.get(rest.size() - 1);
        int rc = 0;
        for (int i = 0; i < rest.size() - 1; i++) {
            String src = rest.get(i);
            String err = copyOne(c, src, dst, rec, verbose);
            if (err != null) { c.e("cp: " + err); rc = 1; }
        }
        return rc;
    }

    /** child 是否等于 parent 或位于 parent 内部 */
    private static boolean isInside(String parent, String child) {
        String p = parent.endsWith("/") ? parent.substring(0, parent.length() - 1) : parent;
        String c = child.endsWith("/") ? child.substring(0, child.length() - 1) : child;
        return c.equals(p) || c.startsWith(p + "/");
    }
    static String copyOne(Ctx c, String srcArg, String dstArg, boolean rec, boolean verbose) {
        String srcAbs = c.a(srcArg), dstAbs = c.a(dstArg);
        /* 防止 cp -r a a 把源目录复制到自身内部：无限递归会让服务卡死 */
        if (isInside(srcAbs, dstAbs)) return "不能把目录复制到自身或其子目录中";
        Map<String, Object> n = Core.node(c.s, srcAbs);
        if (n == null) return "无法访问 '" + srcArg + "': 没有那个文件或目录";
        boolean srcDir = isDir(n);
        if (srcDir && !rec) return "-r 未指定；跳过目录 '" + srcArg + "'";
        Map<String, Object> dn = Core.node(c.s, dstAbs);
        String finalAbs = dstAbs;
        if (dn != null && isDir(dn)) finalAbs = Core.joinPath(dstAbs, Core.baseName(srcAbs));
        if (srcDir) {
            String err = Core.mkdirs(c.s, finalAbs, true);
            if (err != null) return err;
            for (Map<String, Object> k : Core.kids(c.s, srcAbs)) {
                String sub = Core.joinPath(srcAbs, String.valueOf(k.get("name")));
                String subDst = Core.joinPath(finalAbs, String.valueOf(k.get("name")));
                if (isDir(k)) {
                    String e2 = copyOne(c, sub, subDst, true, verbose);
                    if (e2 != null) return e2;
                } else {
                    String e2 = copyFileContent(c, sub, subDst);
                    if (e2 != null) return e2;
                }
            }
        } else {
            String err = copyFileContent(c, srcAbs, finalAbs);
            if (err != null) return err;
        }
        if (verbose) c.o("'" + srcArg + "' -> '" + Core.homeRel(c.s, finalAbs) + "'");
        return null;
    }

    static String copyFileContent(Ctx c, String srcAbs, String dstAbs) {
        Map<String, Object> n = Core.node(c.s, srcAbs);
        if (n == null) return "无法读取 " + srcAbs;
        String lt = linkDisplay(n);
        if (lt != null) {
            int treeUid = Core.inHome(c.s, dstAbs) ? c.s.uid : 0;
            Map<String, Object> p = Core.node(c.s, Core.parentOf(dstAbs));
            if (p == null) return "目标目录不存在";
            dao.update("INSERT INTO fsnode (user_id,parent_id,name,type,content,fsize,deleted,perms,link_target) VALUES (?,?,?,'f','',0,'n','777',?)",
                    new Object[]{ treeUid, ((Number) p.get("id")).intValue(), Core.baseName(dstAbs), lt });
            return null;
        }
        StringBuilder bin = new StringBuilder();
        String content = Core.read(c.s, srcAbs, bin);
        if (content == null) return srcAbs + ": 二进制文件暂不支持复制到 " + (Core.inHome(c.s, dstAbs) ? "主目录" : "系统树");
        return Core.write(c.s, dstAbs, content);
    }

    static int mv(Ctx c, List<String> a) {
        List<String> rest = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) rest.add(x);
        if (rest.size() < 2) { c.e("mv: 缺少目标文件操作数"); return 1; }
        String dst = rest.get(rest.size() - 1);
        int rc = 0;
        for (int i = 0; i < rest.size() - 1; i++) {
            String src = rest.get(i);
            String srcAbs = c.a(src);
            Map<String, Object> n = Core.node(c.s, srcAbs);
            if (n == null) { c.e("mv: 无法统计 '" + src + "': 没有那个文件或目录"); rc = 1; continue; }
            String dstAbs = c.a(dst);
            Map<String, Object> dn = Core.node(c.s, dstAbs);
            String finalAbs = (dn != null && isDir(dn)) ? Core.joinPath(dstAbs, Core.baseName(srcAbs)) : dstAbs;
            /* 防止 mv a a：把节点 parent_id 改成自身 id 会让目录在树中消失 */
            if (isInside(srcAbs, finalAbs)) {
                c.e("mv: 不能把 '" + src + "' 移动/改名到自身或其子目录中");
                rc = 1; continue;
            }
            boolean sameTree = Core.inHome(c.s, srcAbs) == Core.inHome(c.s, finalAbs);
            if (sameTree) {
                // 原地改名 / 移动：先保证父目录存在，再改 parent_id 与名字
                if (Core.inHome(c.s, finalAbs)) {
                    String e2 = ensureParent(c, finalAbs);
                    if (e2 != null) { c.e("mv: " + e2); rc = 1; continue; }
                }
                String newName = Core.baseName(finalAbs);
                int parentSys = Core.inHome(c.s, finalAbs) ? -1 : sysParentId(c, finalAbs);
                long id = ((Number) n.get("id")).intValue();
                if (Core.inHome(c.s, finalAbs)) {
                    int pid = homeParentId(c, finalAbs);
                    dao.update("UPDATE fsnode SET parent_id=?, name=? WHERE id=?", new Object[]{ pid, newName, id });
                } else {
                    int pid = sysParentId(c, finalAbs);
                    dao.update("UPDATE fsnode SET parent_id=?, name=? WHERE id=?", new Object[]{ pid, newName, id });
                }
            } else {
                // 跨树：复制到目标再删除源
                String e2 = copyOne(c, src, dst, true, false);
                if (e2 != null) { c.e("mv: " + e2); rc = 1; continue; }
                String e3 = Core.delete(c.s, srcAbs, !Core.inHome(c.s, srcAbs));
                if (e3 != null) { c.e("mv: " + e3); rc = 1; }
            }
        }
        return rc;
    }

    static int homeParentId(Ctx c, String abs) {
        List<String> cs = Core.homeComps(c.s, abs);
        cs = cs.subList(0, cs.size() - 1);
        Map<String, Object> p = Core.walk(c.s.uid, cs);
        return p == null ? 0 : ((Number) p.get("id")).intValue();
    }

    static String ensureParent(Ctx c, String abs) { return null; }

    static int sysParentId(Ctx c, String abs) {
        List<String> cs = Core.comps(abs);
        cs = cs.subList(0, cs.size() - 1);
        Map<String, Object> p = Core.walk(0, cs);
        return p == null ? 0 : ((Number) p.get("id")).intValue();
    }

    static int rm(Ctx c, List<String> a) {
        boolean rec = false, force = false, interactive = false;
        List<String> rest = new ArrayList<String>();
        for (String x : a) {
            if (x.startsWith("-")) { rec |= x.contains("r") || x.contains("R"); force |= x.contains("f"); interactive |= x.contains("i"); continue; }
            rest.add(x);
        }
        if (rest.isEmpty()) { c.e("rm: 缺少操作数"); return 1; }
        int rc = 0;
        for (String x : rest) {
            String abs = c.a(x);
            Map<String, Object> n = Core.node(c.s, abs);
            if (n == null) {
                if (force) continue;
                c.e("rm: 无法删除 '" + x + "': 没有那个文件或目录"); rc = 1; continue;
            }
            if (isDir(n) && !rec) { c.e("rm: 无法删除 '" + x + "': 是一个目录"); rc = 1; continue; }
            if (abs.equals("/") || abs.equals(c.s.home())) { c.e("rm: 拒绝删除 " + (abs.equals("/") ? "/" : "主目录")); rc = 1; continue; }
            boolean homeTree = Core.inHome(c.s, abs);
            if (!homeTree && !c.s.sudoOk && !abs.startsWith("/tmp/") && !abs.equals("/tmp")) {
                c.e("rm: 无法删除 '" + x + "': 权限不够（系统目录请使用 sudo）");
                rc = 1;
                continue;
            }
            String err = homeTree ? trashNode(c.s.uid, n) : Core.delete(c.s, abs, false);
            if (err != null) { c.e("rm: " + err); rc = 1; }
        }
        return rc;
    }

    static String trashNode(int uid, Map<String, Object> n) {
        // 主目录树：真实移入回收站（图形界面可还原），递归标记整棵子树
        List<Long> ids = new ArrayList<Long>();
        Core.collectIds(uid, I(n.get("id")), ids);
        for (Long id : ids) {
            dao.update("UPDATE fsnode SET deleted='y' WHERE id=? AND user_id=?", new Object[]{ id, uid });
        }
        return null;
    }

    private static long I(Object o) { return o == null ? 0L : ((Number) o).longValue(); }

    /* ---------------- tree / file / stat / du / df ---------------- */
    static int tree(Ctx c, List<String> a) {
        int maxDepth = Integer.MAX_VALUE;
        String target = ".";
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-L") && i + 1 < a.size()) maxDepth = Integer.parseInt(a.get(++i));
            else if (!a.get(i).startsWith("-")) target = a.get(i);
        }
        String abs = c.a(target);
        if (Core.node(c.s, abs) == null) { c.e("tree: " + target + ": 没有那个文件或目录"); return 1; }
        int[] nDir = { 0 }, nFile = { 0 };
        c.w(Core.homeRel(c.s, abs) + "\n");
        treeRec(c, abs, "", 1, maxDepth, nDir, nFile);
        c.w(nDir[0] + " 个目录, " + nFile[0] + " 个文件\n");
        return 0;
    }

    static void treeRec(Ctx c, String abs, String prefix, int depth, int maxDepth, int[] nDir, int[] nFile) {
        if (depth > maxDepth) return;
        List<Map<String, Object>> kids = Core.kids(c.s, abs);
        kids.sort(java.util.Comparator.comparing(k -> String.valueOf(k.get("name")).toLowerCase()));
        for (int i = 0; i < kids.size(); i++) {
            Map<String, Object> k = kids.get(i);
            boolean last = i == kids.size() - 1;
            boolean dir = isDir(k) && linkDisplay(k) == null;
            c.w(prefix + (last ? "└── " : "├── ") + k.get("name") + (dir ? "/" : "") + "\n");
            if (dir) {
                nDir[0]++;
                treeRec(c, Core.joinPath(abs, String.valueOf(k.get("name"))), prefix + (last ? "    " : "│   "), depth + 1, maxDepth, nDir, nFile);
            } else nFile[0]++;
        }
    }

    static int file(Ctx c, List<String> a) {
        int rc = 0;
        for (String f : a) {
            String abs = c.a(f);
            Map<String, Object> n = Core.node(c.s, abs);
            if (n == null) { c.o(f + ": cannot open " + f + " (没有那个文件或目录)"); rc = 1; continue; }
            String lt = linkDisplay(n);
            if (lt != null) c.o(f + ": 软链接指向 " + lt);
            else if (isDir(n)) c.o(f + ": directory");
            else if (n.get("path") != null) c.o(f + ": data");
            else {
                String content = String.valueOf(n.get("content") == null ? "" : n.get("content"));
                String head = content.isEmpty() ? "" : content.substring(0, Math.min(200, content.length()));
                if (head.startsWith("ELF:")) c.o(f + ": ELF 64-bit 可执行文件");
                else if (head.startsWith("CLASS:")) c.o(f + ": compiled Java class data");
                else if (head.startsWith("#!")) c.o(f + ": 脚本, " + head.split("\n")[0].replace("#!", "") + " 解释器");
                else if (content.matches("(?s)[\\x20-\\x7e\\s\\p{IsHan}&&[^\\x00]].*")) c.o(f + ": UTF-8 Unicode text");
                else c.o(f + ": ASCII text");
            }
        }
        return rc;
    }

    static int stat(Ctx c, List<String> a) {
        for (String f : a) {
            String abs = c.a(f);
            Map<String, Object> n = Core.node(c.s, abs);
            if (n == null) { c.e("stat: 无法统计 '" + f + "': 没有那个文件或目录"); return 1; }
            String perm = Core.permStr(n);
            c.o("  文件：" + (Core.inHome(c.s, abs) ? Core.homeRel(c.s, abs) : abs));
            c.o("  大小：" + n.get("fsize") + "       块：8          IO 块：4096   " +
                    (isDir(n) ? "目录" : linkDisplay(n) != null ? "符号链接" : "普通文件"));
            c.o("设备：801h/2049d      Inode：" + n.get("id") + "       硬链接：1");
            c.o("权限：(" + n.get("perms") + "/" + perm + ")  Uid：(1000/" + c.s.user + ")   Gid：(1000/" + c.s.user + ")");
            c.o("最近访问：" + (n.get("created_at") == null ? "-" : n.get("created_at")));
            c.o("最近更改：" + (n.get("created_at") == null ? "-" : n.get("created_at")));
        }
        return 0;
    }

    static int du(Ctx c, List<String> a) {
        boolean s = false, h = false, all = false;
        int maxDepth = 0;
        String target = ".";
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.startsWith("--max-depth=")) maxDepth = Integer.parseInt(x.substring(12));
            else if (x.startsWith("-")) { s |= x.contains("s"); h |= x.contains("h"); all |= x.contains("a"); }
            else target = x;
        }
        String abs = c.a(target);
        if (Core.node(c.s, abs) == null) { c.e("du: 无法访问 '" + target + "': 没有那个文件或目录"); return 1; }
        List<String> allPaths = new ArrayList<String>();
        Core.walkAll(c.s, abs, allPaths);
        List<String> sorted = new ArrayList<String>(allPaths);
        sorted.sort((x, y) -> y.length() - x.length());
        Map<String, Long> sizes = new java.util.HashMap<String, Long>();
        for (String p : sorted) {
            Map<String, Object> n = Core.node(c.s, p);
            long v = n == null ? 0 : ((Number) n.get("fsize")).longValue();
            long sum = v;
            if (!sizes.containsKey(p)) sizes.put(p, 0L);
            sizes.put(p, sizes.get(p) + v);
            String par = Core.parentOf(p);
            while (!par.isEmpty()) {
                sizes.merge(par, v, Long::sum);
                if (par.equals("/")) break;
                par = Core.parentOf(par);
            }
        }
        if (s) {
            long v = sizes.getOrDefault(abs, 0L);
            c.o((h ? Core.sizeStr(v) : String.valueOf(v)) + "\t" + Core.homeRel(c.s, abs));
            return 0;
        }
        for (String p : sorted) {
            int d = Core.comps(p).size() - Core.comps(abs).size();
            if (d > maxDepth && maxDepth > 0) continue;
            Map<String, Object> n = Core.node(c.s, p);
            if (n != null && !isDir(n) && !all) continue;
            long v = sizes.getOrDefault(p, 0L);
            c.o((h ? Core.sizeStr(v) : String.valueOf(v)) + "\t" + Core.homeRel(c.s, p));
        }
        return 0;
    }

    static int df(Ctx c, List<String> a) {
        List<Map<String, Object>> u = dao.select("SELECT quota, used FROM user WHERE id=?", new Object[]{ c.s.uid });
        long quota = u.isEmpty() ? 10485760 : ((Number) u.get(0).get("quota")).longValue();
        long used = u.isEmpty() ? 0 : ((Number) u.get(0).get("used")).longValue();
        boolean i = a.contains("-i");
        if (a.contains("-h") || i) {
            c.o("文件系统          容量  已用  可用 已用% 挂载点");
            long total = quota, used2 = used, free = Math.max(0, total - used2);
            int pct = (int) (used2 * 100 / Math.max(1, total));
            c.o(String.format("/dev/sda1        %4s  %4s  %4s   %2d%% /",
                    Core.sizeStr(total), Core.sizeStr(used2), Core.sizeStr(free), pct));
            c.o("tmpfs            2.0G     0  2.0G    0% /dev/shm");
        } else {
            c.o("文件系统          1K-块      已用      可用 已用% 挂载点");
            c.o(String.format("/dev/sda1     %9d %9d %9d   %2d%% /", quota / 1024, used / 1024, (quota - used) / 1024, used * 100 / Math.max(1, quota)));
        }
        return 0;
    }

    /* ---------------- find / locate ---------------- */
    static int find(Ctx c, List<String> a) {
        String start = ".";
        String namePat = null, type = null;
        String keyword = null;   /* find <关键词>：按名字子串包含匹配 */
        long sizeGt = -1;
        int mtime = Integer.MIN_VALUE;
        int maxDepth = Integer.MAX_VALUE;
        boolean empty = false, delete = false;
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.equals("-name")) namePat = a.get(++i);
            else if (x.equals("-iname")) { namePat = a.get(++i).toLowerCase(); }
            else if (x.equals("-type")) type = a.get(++i);
            else if (x.equals("-size")) {
                String sv = a.get(++i);
                if (sv.startsWith("+")) sizeGt = parseSize(sv.substring(1));
            } else if (x.equals("-mtime")) mtime = Integer.parseInt(a.get(++i));
            else if (x.equals("-mmin")) mtime = 0;
            else if (x.equals("-maxdepth")) maxDepth = Integer.parseInt(a.get(++i));
            else if (x.equals("-empty")) empty = true;
            else if (x.equals("-delete")) delete = true;
            else if (x.equals("-exec")) break;
            else if (!x.startsWith("-") && (x.equals(".") || x.equals("/") || x.equals("~") || x.startsWith("/") || x.startsWith("./") || x.startsWith("~"))) start = x;
            else if (!x.startsWith("-") && namePat == null && keyword == null) {
                /* 裸参数：含通配符走 glob 匹配，否则按名字子串包含匹配 */
                if (x.contains("*") || x.contains("?")) namePat = x;
                else keyword = x;
            }
        }
        String abs = c.a(start);
        if (Core.node(c.s, abs) == null) { c.e("find: '" + start + "': 没有那个文件或目录"); return 1; }
        List<String> all = new ArrayList<String>();
        Core.walkAll(c.s, abs, all);
        List<String> sorted = new ArrayList<String>(all);
        sorted.sort(Comparator.naturalOrder());
        int rc = 0;
        for (String p : sorted) {
            int d = Core.comps(p).size() - Core.comps(abs).size();
            if (d > maxDepth) continue;
            Map<String, Object> n = Core.node(c.s, p);
            if (n == null) continue;
            String name = Core.baseName(p);
            if (keyword != null) {
                /* 关键词：名字包含即命中（大小写不敏感） */
                if (!name.toLowerCase().contains(keyword.toLowerCase())) continue;
            } else if (namePat != null) {
                /* -name/-iname：glob 匹配 */
                boolean ok = a.contains("-iname") ? name.toLowerCase().matches(globToRegex(namePat)) : Parser.matches(name, namePat);
                if (!ok) continue;
            }
            if (type != null) {
                if (type.equals("f") && !isDir(n) == false) continue;
                if (type.equals("d") && !isDir(n)) continue;
                if (type.equals("f") && isDir(n)) continue;
            }
            if (sizeGt >= 0 && ((Number) n.get("fsize")).longValue() <= sizeGt) continue;
            if (empty) {
                if (isDir(n) && !Core.kids(c.s, p).isEmpty()) continue;
                if (!isDir(n) && ((Number) n.get("fsize")).longValue() > 0) continue;
            }
            String display = Core.homeRel(c.s, p);
            if (delete) {
                if (p.equals(abs)) continue;
                String err = Core.delete(c.s, p, !Core.inHome(c.s, p));
                if (err != null) { c.e("find: 无法删除 " + display + ": " + err); rc = 1; }
                continue;
            }
            c.o(display.equals("~") ? "." : display);
        }
        return rc;
    }

    static String globToRegex(String g) {
        StringBuilder b = new StringBuilder();
        for (char ch : g.toCharArray()) {
            if (ch == '*') b.append(".*");
            else if (ch == '?') b.append('.');
            else if ("\\.[]{}()+-^$|".indexOf(ch) >= 0) b.append('\\').append(ch);
            else b.append(ch);
        }
        return "(?i)" + b;
    }

    static long parseSize(String v) {
        try {
            char u = Character.toUpperCase(v.charAt(v.length() - 1));
            String num = Character.isLetter(u) ? v.substring(0, v.length() - 1) : v;
            long n = Long.parseLong(num);
            if (u == 'K') return n * 1024;
            if (u == 'M') return n * 1024 * 1024;
            if (u == 'G') return n * 1024L * 1024 * 1024;
            return n;
        } catch (Exception e) { return -1; }
    }

    static int updatedb(Ctx c, List<String> a) {
        dao.update("DELETE FROM locate_db WHERE user_id=?", new Object[]{ c.s.uid });
        List<String> all = new ArrayList<String>();
        Core.walkAll(c.s, "/", all);
        for (String p : all)
            dao.update("INSERT INTO locate_db (user_id,path) VALUES (?,?)", new Object[]{ c.s.uid, Core.homeRel(c.s, p) });
        return 0;
    }

    static int locate(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("locate: 缺少操作数"); return 1; }
        List<Map<String, Object>> r = dao.select("SELECT path FROM locate_db WHERE user_id=? AND path LIKE ? LIMIT 200",
                new Object[]{ c.s.uid, "%" + a.get(0) + "%" });
        if (r.isEmpty()) c.w("");
        for (Map<String, Object> x : r) c.o(String.valueOf(x.get("path")));
        return 0;
    }

    static int less(Ctx c, List<String> a) {
        String f = null;
        for (String x : a) if (!x.startsWith("-")) f = x;
        int[] rc = { 0 };
        String t = f == null ? c.stdin : load(c, f, rc);
        if (t == null) return rc[0];
        c.w(t.endsWith("\n") ? t : t + "\n");
        c.w("（less: 已输出全部内容，按 q 返回提示符）\n");
        return 0;
    }

    /* ---------------- 权限 ---------------- */
    static int chmod(Ctx c, List<String> a) {
        boolean rec = a.contains("-R");
        String mode = null;
        List<String> files = new ArrayList<String>();
        for (String x : a) {
            if (x.equals("-R")) continue;
            if (mode == null && (x.matches("\\d{3}") || x.matches("[ugoa]*[+-=][rwx]+") || x.matches("[+-=][rwx]+"))) { mode = x; continue; }
            files.add(x);
        }
        if (mode == null || files.isEmpty()) { c.e("chmod: 缺少操作数"); return 1; }
        int rc = 0;
        for (String f : files) {
            String abs = c.a(f);
            List<String> targets = new ArrayList<String>();
            if (rec) Core.walkAll(c.s, abs, targets);
            else targets.add(abs);
            for (String t : targets) {
                Map<String, Object> n = Core.node(c.s, t);
                if (n == null) { c.e("chmod: 无法访问 '" + f + "'"); rc = 1; continue; }
                if (!ownOrSudo(c, t)) { c.e("chmod: 更改 '" + f + "' 的权限: 权限不够（请用 sudo）"); rc = 1; continue; }
                String cur = String.valueOf(n.get("perms"));
                if (n.get("perms") == null) cur = isDir(n) ? "755" : "644";
                String nv = applyMode(cur, mode, isDir(n));
                if (n.get("id") != null && ((Number) n.get("id")).intValue() > 0)
                    dao.update("UPDATE fsnode SET perms=? WHERE id=?", new Object[]{ nv, n.get("id") });
            }
        }
        return rc;
    }

    static boolean ownOrSudo(Ctx c, String abs) {
        /* 与 Core.ownerOf 保持一致：家目录和 /tmp 下的文件都算当前用户可管理 */
        return c.s.sudoOk || Core.ownerOf(c.s, abs);
    }

    static String applyMode(String cur, String mode, boolean dir) {
        if (mode.matches("\\d{3}")) return mode;
        String base = cur.length() == 3 ? cur : (dir ? "755" : "644");
        int[] bits = new int[3];
        for (int i = 0; i < 3; i++) bits[i] = Character.getNumericValue(base.charAt(i));
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([ugoa]*)([+-=])([rwx]+)").matcher(mode);
        while (m.find()) {
            String who = m.group(1).isEmpty() ? "a" : m.group(1);
            char op = m.group(2).charAt(0);
            String perms = m.group(3);
            int mask = 0;
            if (perms.contains("r")) mask |= 4;
            if (perms.contains("w")) mask |= 2;
            if (perms.contains("x")) mask |= 1;
            for (char w : who.toCharArray()) {
                int idx = w == 'u' ? 0 : w == 'g' ? 1 : w == 'o' ? 2 : -1;
                if (idx < 0) { for (int i = 0; i < 3; i++) apply(bits, i, op, mask); }
                else apply(bits, idx, op, mask);
            }
        }
        return "" + bits[0] + bits[1] + bits[2];
    }

    static void apply(int[] bits, int i, char op, int mask) {
        if (op == '+') bits[i] |= mask;
        else if (op == '-') bits[i] &= ~mask;
        else bits[i] = mask;
    }

    static int chown(Ctx c, List<String> a) {
        boolean rec = a.contains("-R");
        String spec = null;
        List<String> files = new ArrayList<String>();
        for (String x : a) {
            if (x.equals("-R")) continue;
            if (spec == null && x.matches("[\\w]+(:[\\w]+)?")) { spec = x; continue; }
            files.add(x);
        }
        if (spec == null || files.isEmpty()) { c.e("chown: 缺少操作数"); return 1; }
        if (!c.s.sudoOk) { c.e("chown: 权限不够（改变属主需要 sudo）"); return 1; }
        String user = spec.split(":")[0];
        int newUid = user.equals("root") ? 0 : CmdBasic.uidOf(user);
        if (newUid < 0) { c.e("chown: 无效用户: " + user); return 1; }
        int rc = 0;
        for (String f : files) {
            List<String> targets = new ArrayList<String>();
            String abs = c.a(f);
            if (rec) Core.walkAll(c.s, abs, targets);
            else targets.add(abs);
            for (String t : targets) {
                Map<String, Object> n = Core.node(c.s, t);
                if (n == null || n.get("id") == null || ((Number) n.get("id")).intValue() <= 0) continue;
                boolean inHome = Core.inHome(c.s, t);
                if (inHome) {
                    dao.update("UPDATE fsnode SET user_id=? WHERE id=?", new Object[]{ newUid, n.get("id") });
                } else {
                    c.e("chown: 系统树文件保持 root 属主");
                }
            }
        }
        return rc;
    }

    static int chgrp(Ctx c, List<String> a) {
        if (a.size() < 2) { c.e("chgrp: 缺少操作数"); return 1; }
        c.o("已修改属组（教学环境属组信息记录在 /etc/group）");
        return 0;
    }
}
