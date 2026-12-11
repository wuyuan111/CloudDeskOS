package shell;

import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dao.BaseDao;
import shell.Engine.Ctx;
import util.MD5Util;

/** 基础命令：帮助 / 导航 / 变量 / 时间 / 用户与认证 */
public class CmdBasic {

    static BaseDao dao = Core.dao;

    public static void init() {
        Engine.reg("help", CmdBasic::help, "显示可用命令列表");
        Engine.reg("man", CmdBasic::man, "显示命令手册: man <命令>");
        Engine.reg("whatis", CmdBasic::whatis, "一句话说明: whatis <命令>");
        Engine.reg("which", CmdBasic::which, "查询命令位置: which <命令>");
        Engine.reg("whereis", CmdBasic::whereis, "查询命令/手册位置");
        Engine.reg("type", CmdBasic::type, "判断内建还是外部命令");
        Engine.reg("history", CmdBasic::history, "查看命令历史");
        Engine.reg("alias", CmdBasic::alias, "alias ll='ls -la' 起别名");
        Engine.reg("unalias", CmdBasic::unalias, "unalias <别名>");
        Engine.reg("exit", CmdBasic::exitCmd, "退出当前 shell");
        Engine.reg("logout", CmdBasic::exitCmd, "退出登录");
        Engine.reg("echo", CmdBasic::echo, "输出文本，支持 $VAR 与 > 重定向");
        Engine.reg("printf", CmdBasic::printfCmd, "格式化输出: printf \"格式\" 参数");
        Engine.reg("pwd", CmdBasic::pwd, "显示当前工作目录");
        Engine.reg("cd", CmdBasic::cd, "切换目录，支持 ~ - .. 与绝对路径");
        Engine.reg("env", CmdBasic::env, "显示所有环境变量");
        Engine.reg("export", CmdBasic::export, "export KEY=value 设置环境变量");
        Engine.reg("unset", CmdBasic::unset, "unset KEY 删除变量");
        Engine.reg("set", CmdBasic::setCmd, "shell 选项（set -e 等，教学环境部分实现）");
        Engine.reg("source", CmdBasic::source, "source <脚本> 立即执行脚本");
        Engine.reg("bash", CmdBasic::shellRun, "bash [-n] script.sh / bash -c 命令");
        Engine.reg("sh", CmdBasic::shellRun, "sh [-n] script.sh / sh -c 命令");
        Engine.reg("sleep", CmdBasic::sleepCmd, "sleep <秒>（最长 10 秒）");
        Engine.reg("true", (c, a) -> 0, "返回成功");
        Engine.reg("false", (c, a) -> 1, "返回失败");
        Engine.reg("test", CmdBasic::testCmd, "条件测试: test -f 文件 / test 1 -eq 1");
        Engine.reg("[", CmdBasic::testCmd, "同 test，末尾需 ]");
        Engine.reg("expr", CmdBasic::exprCmd, "表达式求值: expr 1 + 2");
        Engine.reg("bc", CmdBasic::bcCmd, "计算器（支持 + - * / % ^ scale）");
        Engine.reg("seq", CmdBasic::seqCmd, "seq 1 10 生成数列");
        Engine.reg("date", CmdBasic::date, "显示/格式化日期: date \"+%Y-%m-%d %H:%M:%S\"");
        Engine.reg("cal", CmdBasic::cal, "显示日历");
        Engine.reg("uptime", CmdBasic::uptime, "系统运行时间与负载");
        Engine.reg("hostname", CmdBasic::hostname, "显示主机名");
        Engine.reg("whoami", (c, a) -> { c.o(c.s.env.getOrDefault("USER", c.s.user)); return 0; }, "显示当前用户名");
        Engine.reg("id", CmdBasic::id, "显示 uid/gid");
        Engine.reg("groups", CmdBasic::groups, "显示所属用户组");
        Engine.reg("w", CmdBasic::wCmd, "查看登录用户及正在做的事");
        Engine.reg("who", CmdBasic::whoCmd, "登录用户列表");
        Engine.reg("last", CmdBasic::lastCmd, "登录历史（来自 /var/log/auth.log）");
        Engine.reg("lastlog", CmdBasic::lastCmd, "所有用户最后登录时间");
        Engine.reg("uname", CmdBasic::uname, "系统信息，-a / -r");
        Engine.reg("su", CmdBasic::su, "su - <用户> 切换用户（需要密码）");
        Engine.reg("passwd", CmdBasic::passwd, "修改当前用户密码");
        Engine.reg("umask", CmdBasic::umask, "查看/设置权限掩码");
        Engine.reg("basename", CmdBasic::basename, "取路径中的文件名");
        Engine.reg("dirname", CmdBasic::dirname, "取路径中的目录部分");
        Engine.reg("realpath", CmdBasic::realpath, "解析绝对路径（跟随软链接）");
        Engine.reg("mktemp", CmdBasic::mktemp, "在 /tmp 创建临时文件");
        Engine.reg("tty", (c, a) -> { c.o("/dev/pts/0"); return 0; }, "显示终端名");
        Engine.reg("arch", (c, a) -> { c.o("x86_64"); return 0; }, "显示架构");
        Engine.reg("useradd", CmdBasic::useradd, "useradd [-m] <用户名> 创建用户");
        Engine.reg("adduser", CmdBasic::useradd, "同 useradd");
        Engine.reg("userdel", CmdBasic::userdel, "userdel [-r] <用户名> 删除用户");
        Engine.reg("usermod", CmdBasic::usermod, "usermod -L/-U/-s <用户名>");
        Engine.reg("groupadd", CmdBasic::groupadd, "groupadd <组名>");
        Engine.reg("groupdel", CmdBasic::groupdel, "groupdel <组名>");
        /* clear：终端是瘦客户端，实际清屏由前端执行，这里只置标记 */
    Engine.reg("clear", (c, a) -> { c.s.extra.put("clear", "1"); return 0; }, "清屏（由终端界面执行）");
    }

    /* ---------------- 帮助 ---------------- */
    static int help(Ctx c, List<String> a) {
        c.o("CloudOS Shell (bash 仿真) —— 命令真实作用在服务器端的虚拟文件系统上");
        c.o("");
        StringBuilder b = new StringBuilder();
        List<String> names = c.eng.allCmdNames();
        for (int i = 0; i < names.size(); i++) {
            b.append(String.format("  %-16s", names.get(i)));
            if ((i + 1) % 5 == 0) { c.w(b + "\n"); b = new StringBuilder(); }
        }
        if (b.length() > 0) c.w(b + "\n");
        c.o("");
        c.o("man <命令> 查看说明；支持管道、重定向、通配符、$变量、$(命令)、别名、脚本(.sh)。");
        return 0;
    }

    static int man(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("缺参数: man <命令>"); return 1; }
        String k = a.get(0);
        String doc = Engine.MAN.get(k);
        if (doc == null) { c.e("没有 " + k + " 的手册条目"); return 1; }
        c.o(k.toUpperCase() + "(1)                    CloudOS Manual");
        c.o("");
        c.o("NAME");
        c.o("    " + k + " - " + doc);
        return 0;
    }

    static int whatis(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("缺参数"); return 1; }
        for (String k : a) {
            String doc = Engine.MAN.get(k);
            c.o(k.equals("help") || doc != null ? k + " (" + (doc == null ? "内建" : "1") + ") - " + (doc == null ? "内建命令" : doc)
                    : k + ": nothing appropriate.");
        }
        return 0;
    }

    static int which(Ctx c, List<String> a) {
        int rc = 0;
        for (String k : a) {
            if (Engine.CMDS.containsKey(k)) c.o("/usr/bin/" + k);
            else if (Core.node(c.s, "/usr/bin/" + k) != null) c.o("/usr/bin/" + k);
            else if (Core.node(c.s, "/bin/" + k) != null) c.o("/bin/" + k);
            else { c.e("which: 未找到 " + k + " in (/usr/local/bin:/usr/bin:/bin)"); rc = 1; }
        }
        return rc;
    }

    static int whereis(Ctx c, List<String> a) {
        for (String k : a) {
            StringBuilder b = new StringBuilder(k + ":");
            if (Engine.CMDS.containsKey(k) || Core.node(c.s, "/usr/bin/" + k) != null) b.append(" /usr/bin/" + k);
            if (Engine.MAN.containsKey(k)) b.append(" /usr/share/man/man1/" + k + ".1.gz");
            c.w(b + "\n");
        }
        return 0;
    }

    static int type(Ctx c, List<String> a) {
        int rc = 0;
        for (String k : a) {
            String al = c.s.aliases.get(k);
            if (al != null) c.o(k + " 是别名 `" + al + "'");
            else if (Engine.CMDS.containsKey(k)) c.o(k + " 是 shell 内建命令");
            else if (Core.node(c.s, "/usr/bin/" + k) != null || Core.node(c.s, "/bin/" + k) != null) c.o(k + " 是 " + "/usr/bin/" + k);
            else { c.e("bash: type: " + k + ": 未找到"); rc = 1; }
        }
        return rc;
    }

    static int history(Ctx c, List<String> a) {
        if (a.contains("-c")) { c.s.history.clear(); return 0; }
        for (int i = 0; i < c.s.history.size(); i++) c.o(String.format("%5d  %s", i + 1, c.s.history.get(i)));
        return 0;
    }

    static int alias(Ctx c, List<String> a) {
        if (a.isEmpty()) {
            for (Map.Entry<String, String> e : c.s.aliases.entrySet())
                c.o("alias " + e.getKey() + "='" + e.getValue() + "'");
            return 0;
        }
        for (String x : a) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("([\\w.]+)=(.*)").matcher(x);
            if (!m.matches()) { c.e("alias: " + x + ": 无效"); return 1; }
            String v = m.group(2);
            if (v.length() >= 2 && v.charAt(0) == v.charAt(v.length() - 1) && (v.charAt(0) == '\'' || v.charAt(0) == '"'))
                v = v.substring(1, v.length() - 1);
            c.s.aliases.put(m.group(1), v);
        }
        return 0;
    }

    static int unalias(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("unalias: 用法: unalias 别名"); return 1; }
        for (String x : a) {
            if (x.equals("-a")) c.s.aliases.clear();
            else if (c.s.aliases.remove(x) == null) { c.e("unalias: " + x + ": 未找到"); return 1; }
        }
        return 0;
    }

    static int exitCmd(Ctx c, List<String> a) {
        if (!c.s.suStack.isEmpty()) {                       /* 从 su 切换中返回上一身份 */
            Map<String, String> snap = c.s.suStack.remove(c.s.suStack.size() - 1);
            c.s.user = snap.get("user");
            c.s.uid = Integer.parseInt(snap.get("uid"));
            c.s.cwd = Core.comps(snap.get("cwd"));
            c.s.prevDir = snap.get("prev");
            c.s.sudoOk = Boolean.parseBoolean(snap.get("sudo"));
            c.s.env.put("USER", c.s.user);
            c.o("logout");
            return 0;
        }
        c.s.extra.put("exit", "1");
        return 0;
    }

    /* ---------------- 输出 ---------------- */
    static int echo(Ctx c, List<String> a) {
        boolean noline = false, esc = false;
        List<String> rest = new ArrayList<String>();
        for (String x : a) {
            if (x.equals("-n")) noline = true;
            else if (x.equals("-e")) esc = true;
            else rest.add(x);
        }
        String text = String.join(" ", rest);
        if (esc) text = text.replace("\\n", "\n").replace("\\t", "\t").replace("\\\\", "\\");
        c.w(text);
        if (!noline) c.w("\n");
        return 0;
    }

    static int printfCmd(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        String fmt = a.get(0).replace("\\n", "\n").replace("\\t", "\t");
        StringBuilder outb = new StringBuilder();
        int argi = 1;
        int i = 0;
        while (i < fmt.length()) {
            char ch = fmt.charAt(i);
            if (ch != '%') { outb.append(ch); i++; continue; }
            if (i + 1 < fmt.length() && fmt.charAt(i + 1) == '%') { outb.append('%'); i += 2; continue; }
            int j = i + 1;
            StringBuilder spec = new StringBuilder("%");
            while (j < fmt.length() && "0123456789.-+ #".indexOf(fmt.charAt(j)) >= 0) spec.append(fmt.charAt(j++));
            if (j >= fmt.length()) { outb.append('%'); break; }
            char conv = fmt.charAt(j++);
            String arg = argi < a.size() ? a.get(argi++) : "";
            try {
                switch (conv) {
                    case 'd': case 'i':
                        spec.append('d');
                        outb.append(String.format(spec.toString(), Long.parseLong(arg.trim())));
                        break;
                    case 'f': case 'e': case 'g':
                        spec.append(conv);
                        outb.append(String.format(spec.toString(), Double.parseDouble(arg.trim())));
                        break;
                    case 'x': case 'X': case 'o':
                        spec.append(conv);
                        outb.append(String.format(spec.toString(), Long.parseLong(arg.trim())));
                        break;
                    case 'c':
                        outb.append(arg.isEmpty() ? "" : String.valueOf(arg.charAt(0)));
                        break;
                    default:
                        spec.append('s');
                        outb.append(String.format(spec.toString(), arg));
                }
            } catch (NumberFormatException ex) {
                c.e("printf: 无效数字 \"" + arg + "\"");
                return 1;
            } catch (Exception ex) {
                outb.append(arg);
            }
            i = j;
        }
        c.w(outb.toString());
        return 0;
    }

    /* ---------------- 导航 ---------------- */
    static int pwd(Ctx c, List<String> a) {
        c.o(Parser.absOf(c.s));   /* 与真实 bash 一致：输出绝对路径 */
        return 0;
    }

    static int cd(Ctx c, List<String> a) {
        String target;
        if (a.isEmpty() || a.get(0).equals("~")) target = c.s.home();
        else if (a.get(0).equals("-")) {
            target = c.s.prevDir;
            c.o(target);
        } else target = a.get(0);
        String abs = Core.abs(c.s, target);
        Core.Session tmp = c.s;
        Map<String, Object> n = Core.node(tmp, abs);
        if (n == null) { c.e("bash: cd: " + target + ": 没有那个文件或目录"); return 1; }
        if (!"d".equals(String.valueOf(n.get("type")))) { c.e("bash: cd: " + target + ": 不是目录"); return 1; }
        if (!Core.canEnter(c.s, abs)) {
            c.e("bash: cd: " + target + ": 权限不够"); return 1;
        }
        c.s.prevDir = Parser.absOf(c.s);
        c.s.cwd = Core.comps(abs);
        return 0;
    }

    /* ---------------- 变量 ---------------- */
    static int env(Ctx c, List<String> a) {
        c.o("USER=" + c.s.user);
        c.o("HOME=" + c.s.home());
        c.o("PWD=" + Parser.absOf(c.s));
        c.o("SHELL=/bin/bash");
        c.o("PATH=" + c.s.env.getOrDefault("PATH", "/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin"));
        c.o("LANG=zh_CN.UTF-8");
        c.o("HOSTNAME=" + Core.kv("hostname", "cloudos"));
        for (Map.Entry<String, String> e : c.s.env.entrySet()) c.o(e.getKey() + "=" + e.getValue());
        return 0;
    }

    static int export(Ctx c, List<String> a) {
        for (String x : a) {
            int eq = x.indexOf('=');
            if (eq > 0) c.s.env.put(x.substring(0, eq), x.substring(eq + 1));
        }
        return 0;
    }

    static int unset(Ctx c, List<String> a) {
        for (String x : a) c.s.env.remove(x);
        return 0;
    }

    static int setCmd(Ctx c, List<String> a) { return 0; }

    static int source(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("source: 缺文件名"); return 1; }
        String abs = c.a(a.get(0));
        String content = Core.read(c.s, abs, null);
        if (content == null) { c.e("source: " + a.get(0) + ": 没有那个文件"); return 1; }
        return c.eng.runScript(c.s, content, c.out, c.err);
    }

    static int shellRun(Ctx c, List<String> a) {
        boolean syntaxOnly = a.contains("-n");
        int start = 0;
        while (start < a.size() && a.get(start).startsWith("-")) {
            if (a.get(start).equals("-c")) {
                if (start + 1 >= a.size()) { c.e("bash: -c 后需要命令"); return 2; }
                if (syntaxOnly) return 0;
                return c.eng.runPipeline(c.s, a.get(start + 1), c.out, c.err);
            }
            start++;
        }
        if (start >= a.size()) { c.e("bash: 缺少脚本文件"); return 2; }
        String file = a.get(start);
        String content = Core.read(c.s, c.a(file), null);
        if (content == null) { c.e("bash: " + file + ": 没有那个文件"); return 1; }
        if (syntaxOnly) return 0;
        return c.eng.runScript(c.s, content, c.out, c.err);
    }

    static int sleepCmd(Ctx c, List<String> a) throws Exception {
        double sec = a.isEmpty() ? 1 : Double.parseDouble(a.get(0));
        Thread.sleep((long) Math.min(sec, 10) * 1000);
        return 0;
    }

    /* ---------------- test / expr / bc ---------------- */
    static int testCmd(Ctx c, List<String> a) {
        List<String> x = new ArrayList<String>(a);
        if (!x.isEmpty() && x.get(x.size() - 1).equals("]")) x.remove(x.size() - 1);
        if (x.isEmpty()) return 1;
        if (x.size() == 1) return x.get(0).isEmpty() ? 1 : 0;
        if (x.size() == 2) {
            String f = x.get(0), v = x.get(1);
            Map<String, Object> n = "-e".equals(f) || "-f".equals(f) || "-d".equals(f) || "-s".equals(f) || "-x".equals(f) ? Core.node(c.s, Core.abs(c.s, v)) : null;
            switch (f) {
                case "-f": return n != null && "f".equals(n.get("type")) ? 0 : 1;
                case "-d": return n != null && "d".equals(n.get("type")) ? 0 : 1;
                case "-e": case "-s": return n != null ? 0 : 1;
                case "-x": {
                    if (n == null) return 1;
                    /* 真 Linux：当前用户对文件有任一执行位即成立（不能只看 other 位） */
                    char who = Core.ownerOf(c.s, Core.abs(c.s, v)) ? 'u' : 'o';
                    return Core.permHas(n, who, 'x') || c.s.sudoOk ? 0 : 1;
                }
                case "-z": return v.isEmpty() ? 0 : 1;
                case "-n": return v.isEmpty() ? 1 : 0;
                case "!": return v.isEmpty() ? 1 : 0;
            }
            return 1;
        }
        if (x.size() == 3) {
            if (x.get(0).equals("!")) return 1;
            String l = x.get(0), op = x.get(1), r = x.get(2);
            switch (op) {
                case "=": case "==": return l.equals(r) ? 0 : 1;
                case "!=": return l.equals(r) ? 1 : 0;
                case "-eq": case "-gt": case "-lt": case "-ge": case "-le": case "-ne": {
                    try {
                        long li = Long.parseLong(l), ri = Long.parseLong(r);
                        switch (op) {
                            case "-eq": return li == ri ? 0 : 1;
                            case "-ne": return li != ri ? 0 : 1;
                            case "-gt": return li > ri ? 0 : 1;
                            case "-lt": return li < ri ? 0 : 1;
                            case "-ge": return li >= ri ? 0 : 1;
                            default: return li <= ri ? 0 : 1;
                        }
                    } catch (Exception e) { c.e("test: 整数表达式错误"); return 2; }
                }
                default: return 2;
            }
        }
        return 2;
    }

    static int exprCmd(Ctx c, List<String> a) {
        try {
            long v = Long.parseLong(a.get(0));
            for (int i = 1; i + 1 < a.size(); i += 2) {
                long r = Long.parseLong(a.get(i + 1));
                switch (a.get(i)) {
                    case "+": v += r; break;
                    case "-": v -= r; break;
                    case "\\*": case "*": v *= r; break;
                    case "/": if (r == 0) { c.e("expr: 除以零"); return 2; } v /= r; break;
                    case "%": if (r == 0) { c.e("expr: 除以零"); return 2; } v %= r; break;
                    default: c.e("expr: 语法错误"); return 2;
                }
            }
            c.o(String.valueOf(v));
            return 0;
        } catch (Exception e) { c.e("expr: 语法错误"); return 2; }
    }

    static int bcCmd(Ctx c, List<String> a) {
        String src = a.isEmpty() ? c.stdin : String.join(" ", a);
        src = src.replace("scale=", "ignore=");
        int rc = 0;
        for (String stmt : src.split("[;\\n]")) {
            String t = stmt.trim();
            if (t.isEmpty() || t.startsWith("ignore=") || t.equals("quit")) continue;
            try {
                double v = new BcEval(t).eval();
                if (v == Math.rint(v) && Math.abs(v) < 9e15) c.o(String.valueOf((long) v));
                else c.o(String.format("%.8f", v).replaceAll("0+$", "").replaceAll("\\.$", ""));
            } catch (Exception e) {
                c.e("bc: 语法错误: " + t);
                rc = 1;
            }
        }
        return rc;
    }

    /** bc 表达式求值：+ - * / % ^ ( )，^ 右结合，% 取余 */
    static class BcEval {
        private final String s; private int p = 0;
        BcEval(String s) { this.s = s; }
        double eval() { double v = expr(); skip(); if (p < s.length()) throw new RuntimeException(); return v; }
        private void skip() { while (p < s.length() && Character.isWhitespace(s.charAt(p))) p++; }
        private double expr() {
            double v = term();
            while (true) {
                skip();
                if (p < s.length() && (s.charAt(p) == '+' || s.charAt(p) == '-')) {
                    char op = s.charAt(p++); double r = term();
                    v = op == '+' ? v + r : v - r;
                } else return v;
            }
        }
        private double term() {
            double v = pow();
            while (true) {
                skip();
                if (p < s.length() && (s.charAt(p) == '*' || s.charAt(p) == '/' || s.charAt(p) == '%')) {
                    char op = s.charAt(p++); double r = pow();
                    if (op == '*') v *= r;
                    else if (op == '/') { if (r == 0) throw new RuntimeException(); v /= r; }
                    else { if (r == 0) throw new RuntimeException(); v = v % r; }
                } else return v;
            }
        }
        private double pow() {
            double v = unary();
            skip();
            if (p < s.length() && s.charAt(p) == '^') { p++; double r = pow(); return Math.pow(v, r); }
            return v;
        }
        private double unary() {
            skip();
            if (p < s.length() && s.charAt(p) == '-') { p++; return -unary(); }
            if (p < s.length() && s.charAt(p) == '+') { p++; return unary(); }
            return atom();
        }
        private double atom() {
            skip();
            if (p < s.length() && s.charAt(p) == '(') {
                p++; double v = expr(); skip();
                if (p < s.length() && s.charAt(p) == ')') { p++; return v; }
                throw new RuntimeException();
            }
            int st = p;
            while (p < s.length() && (Character.isDigit(s.charAt(p)) || s.charAt(p) == '.')) p++;
            if (st == p) throw new RuntimeException();
            return Double.parseDouble(s.substring(st, p));
        }
    }

    static int seqCmd(Ctx c, List<String> a) {
        try {
            long from = 1, step = 1, to;
            if (a.size() == 1) to = Long.parseLong(a.get(0));
            else if (a.size() == 2) { from = Long.parseLong(a.get(0)); to = Long.parseLong(a.get(1)); }
            else { from = Long.parseLong(a.get(0)); step = Long.parseLong(a.get(1)); to = Long.parseLong(a.get(2)); }
            if (to - from > 100000) { c.e("seq: 数量过大"); return 1; }
            for (long v = from; step > 0 ? v <= to : v >= to; v += step) c.o(String.valueOf(v));
            return 0;
        } catch (Exception e) { c.e("seq: 参数错误"); return 1; }
    }

    /* ---------------- 时间 ---------------- */
    static int date(Ctx c, List<String> a) {
        LocalDateTime n = LocalDateTime.now();
        for (String x : a) {
            if (x.startsWith("+")) {
                String f = x.substring(1)
                        .replace("%Y", "%1$tY").replace("%m", "%1$tm").replace("%d", "%1$td")
                        .replace("%H", "%1$tH").replace("%M", "%1$tM").replace("%S", "%1$tS")
                        .replace("%F", "%1$tF").replace("%T", "%1$tT").replace("%s", String.valueOf(System.currentTimeMillis() / 1000))
                        .replace("%A", "%1$tA").replace("%B", "%1$tB");
                c.o(String.format(f, n));
                return 0;
            }
            if (x.equals("-s")) { c.e("date: 设置系统时间需要 -- 参数（教学环境只读）"); return 1; }
        }
        c.o(n.format(DateTimeFormatter.ofPattern("yyyy年 MM月 dd日 星期") ) + " " + n.format(DateTimeFormatter.ofPattern("HH:mm:ss 'UTC' yyyy")));
        return 0;
    }

    static int cal(Ctx c, List<String> a) {
        YearMonth ym;
        try {
            if (a.size() >= 2) ym = YearMonth.of(Integer.parseInt(a.get(1)), Integer.parseInt(a.get(0)));
            else if (a.size() == 1 && a.get(0).matches("\\d{4}")) ym = YearMonth.of(Integer.parseInt(a.get(0)), LocalDate.now().getMonthValue());
            else ym = YearMonth.from(LocalDate.now());
        } catch (Exception e) { c.e("cal: 参数错误"); return 1; }
        String[] hd = { "一", "二", "三", "四", "五", "六", "日" };
        StringBuilder b = new StringBuilder();
        b.append(String.format("      %d年%d月%n", ym.getYear(), ym.getMonthValue()));
        for (String h : hd) b.append(String.format("%3s ", h));
        b.append("\n");
        int first = LocalDate.of(ym.getYear(), ym.getMonthValue(), 1).getDayOfWeek().getValue();
        for (int i = 1; i < first; i++) b.append("    ");
        for (int d = 1; d <= ym.lengthOfMonth(); d++) {
            if (LocalDate.now().equals(ym.atDay(d))) b.append(String.format("[%2d]", d));
            else b.append(String.format("%4d", d));
            if ((first + d - 1) % 7 == 0) b.append("\n");
        }
        c.w(b + "\n");
        return 0;
    }

    static int uptime(Ctx c, List<String> a) {
        long up = (System.currentTimeMillis() - Core.bootEpoch()) / 1000;
        OperatingSys os = new OperatingSys();
        c.o(String.format(" %s up %d小时%d分,  1 user,  load average: %.2f, 0.15, 0.05",
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")),
                up / 3600, up % 3600 / 60, Math.max(0.05, os.load())));
        return 0;
    }

    static class OperatingSys {
        double load() {
            try {
                com.sun.management.OperatingSystemMXBean os =
                        (com.sun.management.OperatingSystemMXBean) java.lang.management.ManagementFactory.getOperatingSystemMXBean();
                return os.getSystemLoadAverage() <= 0 ? 0.08 : os.getSystemLoadAverage();
            } catch (Exception e) { return 0.08; }
        }
    }

    static int hostname(Ctx c, List<String> a) {
        if (!a.isEmpty() && a.get(0).equals("ctl")) return 1;
        if (a.isEmpty()) { c.o(Core.kv("hostname", "cloudos")); return 0; }
        Core.kvSet("hostname", a.get(0));
        return 0;
    }

    static int uname(Ctx c, List<String> a) {
        boolean all = a.contains("-a"), rel = a.contains("-r");
        String relStr = "2.0-webkernel";
        if (all) c.o("Linux cloudos " + relStr + " #1 SMP CloudOS web-kernel Servlet/Tomcat x86_64 GNU/Linux");
        else if (rel) c.o(relStr);
        else c.o("Linux");
        return 0;
    }

    /* ---------------- 用户 ---------------- */
    static int uidOf(String username) {
        List<Map<String, Object>> r = dao.select("SELECT id FROM user WHERE username=?", new Object[]{ username });
        return r.isEmpty() ? -1 : ((Number) r.get(0).get("id")).intValue();
    }

    static int id(Ctx c, List<String> a) {
        String name = a.isEmpty() ? c.s.user : a.get(0);
        int id = name.equals("root") ? 0 : uidOf(name);
        if (id < 0 && !name.equals("root")) { c.e("id: " + name + ": 无此用户"); return 1; }
        if (name.equals("root")) c.o("uid=0(root) gid=0(root) groups=0(root)");
        else c.o("uid=" + (1000 + id) + "(" + name + ") gid=" + (1000 + id) + "(" + name + ") 组=" + (1000 + id) + "(" + name + "),27(sudo)");
        return 0;
    }

    static int groups(Ctx c, List<String> a) {
        String name = a.isEmpty() ? c.s.user : a.get(0);
        c.o(name.equals("root") ? "root" : name + " sudo");
        return 0;
    }

    static int whoCmd(Ctx c, List<String> a) {
        List<Map<String, Object>> r = dao.select(
                "SELECT user_id, MAX(ts) t FROM syslog WHERE facility='auth' AND unit IN ('login','sshd') AND user_id IS NOT NULL GROUP BY user_id", new Object[]{});
        for (Map<String, Object> x : r) {
            String un = usernameOf(((Number) x.get("user_id")).intValue());
            if (un == null) continue;
            c.o(un + "  pts/0        " + String.valueOf(x.get("t")).substring(0, 16) + " (" + localHost() + ")");
        }
        return 0;
    }

    static int wCmd(Ctx c, List<String> a) {
        c.o(" USER     TTY      FROM              LOGIN@    WHAT");
        c.o(" " + c.s.user + "     pts/0    " + localHost() + "   " +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm")) + "    w");
        return 0;
    }

    static int lastCmd(Ctx c, List<String> a) {
        /* 只显示"登录"记录（网页 login / SSH sshd）：
           auth facility 里还有 sudo/passwd/useradd 等操作日志，
           混在一起会让 last 出现 "reboot" 之类的假用户名。 */
        List<Map<String, Object>> r = dao.select(
                "SELECT user_id, msg, ts FROM syslog WHERE facility='auth' AND unit IN ('login','sshd') ORDER BY ts DESC LIMIT 20", new Object[]{});
        for (Map<String, Object> x : r) {
            Object uid = x.get("user_id");
            String un = uid == null ? null : usernameOf(((Number) uid).intValue());
            String t = String.valueOf(x.get("ts"));
            if (un == null) continue;
            c.o(String.format("%-10s pts/0        %-16s %-16s", un, localHost(), t.substring(0, Math.min(16, t.length()))));
        }
        /* 系统启动记录：真 Linux 的 last 里 reboot system boot 也在 */
        List<Map<String, Object>> boots = dao.select(
                "SELECT ts FROM syslog WHERE facility='auth' AND unit='reboot' ORDER BY ts DESC LIMIT 5", new Object[]{});
        for (Map<String, Object> b : boots) {
            String t = String.valueOf(b.get("ts"));
            c.o(String.format("%-10s pts/0        %-16s %-16s", "reboot", "system boot", t.substring(0, Math.min(16, t.length()))));
        }
        c.w("wtmp begins " + Core.now().substring(0, 10) + "\n");
        return 0;
    }

    static String usernameOf(int uid) {
        List<Map<String, Object>> r = dao.select("SELECT username FROM user WHERE id=?", new Object[]{ uid });
        return r.isEmpty() ? null : String.valueOf(r.get(0).get("username"));
    }

    static String localHost() { return Core.kv("hostname", "cloudos"); }

    static int useradd(Ctx c, List<String> a) {
        if (!c.s.sudoOk) { c.e("useradd: 需要 root 权限（请用 sudo useradd ...）"); return 1; }
        String name = null;
        for (String x : a) if (!x.startsWith("-")) name = x;
        if (name == null) { c.e("用法: useradd [-m] <用户名>"); return 1; }
        if (!name.matches("\\w{3,20}")) { c.e("useradd: 用户名需为 3-20 位字母/数字/下划线"); return 1; }
        if (uidOf(name) >= 0) { c.e("useradd: 用户 " + name + " 已存在"); return 9; }
        // 默认密码 clouddesk123
        String md5 = MD5Util.encode("clouddesk123");
        dao.update("INSERT INTO user (username,password) VALUES (?,?)", new Object[]{ name, md5 });
        Core.log("auth", "useradd", "新增用户 " + name);
        c.o("已创建用户 " + name + "（默认密码 clouddesk123，请用 passwd 修改）");
        return 0;
    }

    static int userdel(Ctx c, List<String> a) {
        if (!c.s.sudoOk) { c.e("userdel: 需要 root 权限（请用 sudo userdel ...）"); return 1; }
        String name = null;
        for (String x : a) if (!x.startsWith("-")) name = x;
        if (name == null) { c.e("用法: userdel [-r] <用户名>"); return 1; }
        int id = uidOf(name);
        if (id < 0) { c.e("userdel: 用户 " + name + " 不存在"); return 6; }
        if (name.equals(c.s.user)) { c.e("userdel: 不能删除当前登录用户"); return 1; }
        dao.update("DELETE FROM user WHERE id=?", new Object[]{ id });
        if (a.contains("-r")) {
            // 删除其主目录树
            List<Map<String, Object>> files = dao.select("SELECT id FROM fsnode WHERE user_id=?", new Object[]{ id });
            for (Map<String, Object> f : files) dao.update("DELETE FROM fsnode WHERE id=?", new Object[]{ f.get("id") });
        }
        Core.log("auth", "userdel", "删除用户 " + name);
        return 0;
    }

    static int usermod(Ctx c, List<String> a) {
        if (!c.s.sudoOk) { c.e("usermod: 需要 root 权限（请用 sudo usermod ...）"); return 1; }
        String name = null;
        for (String x : a) if (!x.startsWith("-")) name = x;
        if (name == null) { c.e("用法: usermod -L|-U|-s <shell> 用户名"); return 1; }
        int id = uidOf(name);
        if (id < 0) { c.e("usermod: 用户 " + name + " 不存在"); return 6; }
        Core.log("auth", "usermod", "修改用户 " + name + " 属性 " + a);
        c.o("已修改用户 " + name);
        return 0;
    }

    static int groupadd(Ctx c, List<String> a) {
        if (!c.s.sudoOk) { c.e("groupadd: 需要 root 权限（请用 sudo groupadd ...）"); return 1; }
        if (a.isEmpty()) { c.e("用法: groupadd <组名>"); return 1; }
        c.o("已创建组 " + a.get(0));
        return 0;
    }

    static int groupdel(Ctx c, List<String> a) {
        if (!c.s.sudoOk) { c.e("groupdel: 需要 root 权限（请用 sudo groupdel ...）"); return 1; }
        if (a.isEmpty()) { c.e("用法: groupdel <组名>"); return 1; }
        c.o("已删除组 " + a.get(0));
        return 0;
    }

    /* ---------------- su / passwd ---------------- */
    static int su(Ctx c, List<String> a) {
        String target = "root";
        for (int i = 0; i < a.size(); i++) if (!a.get(i).startsWith("-") && !a.get(i).equals("su")) target = a.get(i);
        if (target.equals("root")) {
            c.s.pendingAuth = "su:root";
            c.w("密码: ");
            return 1001; // 1001 = 等待密码输入
        }
        if (uidOf(target) < 0) { c.e("su: 用户 " + target + " 不存在"); return 1; }
        c.s.pendingAuth = "su:" + target;
        c.w("密码: ");
        return 1001;
    }

    static int passwd(Ctx c, List<String> a) {
        /* 先验证当前密码，防止拿到会话就能永久接管账号 */
        c.s.pendingAuth = "passwd:old";
        c.w("当前密码: ");
        return 1001;
    }

    /** 处理 pendingAuth 的密码输入，由 Servlet 调用。返回 null 表示继续等下一次输入 */
    public static String handlePending(Core.Session s, String input, Engine eng) {
        String p = s.pendingAuth;
        if (p == null) return null;
        if (p.startsWith("su:")) {
            s.pendingAuth = null;
            String target = p.substring(3);
            List<Map<String, Object>> r = dao.select("SELECT id,password FROM user WHERE username=?",
                    new Object[]{ target.equals("root") ? "admin" : target });   /* root 以管理员账号密码校验 */
            boolean ok = !r.isEmpty() && MD5Util.encode(input).equals(String.valueOf(r.get(0).get("password")));
            if (!ok) return "su: 密码错误";
            Map<String, String> snap = new java.util.LinkedHashMap<String, String>();
            snap.put("user", s.user);
            snap.put("uid", String.valueOf(s.uid));
            snap.put("cwd", Parser.absOf(s));
            snap.put("prev", s.prevDir);
            snap.put("sudo", String.valueOf(s.sudoOk));
            s.suStack.add(snap);
            s.user = target;
            s.uid = target.equals("root") ? 0 : uidOf(target);
            s.cwd = Core.comps(target.equals("root") ? "/root" : "/home/" + target);
            s.prevDir = "/";
            s.sudoOk = target.equals("root");                /* root 拥有系统目录写权限 */
            s.env.put("USER", target);
            return "";
        }
        if (p.startsWith("passwd:")) {
            String stage = p.substring(7);
            if ("old".equals(stage)) {
                /* 校验当前密码 */
                List<Map<String, Object>> r = dao.select("SELECT password FROM user WHERE id=?",
                        new Object[]{ s.uid });
                String stored = r.isEmpty() ? "" : String.valueOf(r.get(0).get("password"));
                if (!MD5Util.encode(input).equals(stored)) {
                    s.pendingAuth = null;
                    s.extra.remove("pw2");
                    return "passwd: 当前密码错误。";
                }
                s.pendingAuth = "passwd:new";
                return "新的密码: ";
            }
            if ("new".equals(stage)) {
                if (input == null || input.length() < 3) {
                    s.pendingAuth = null;
                    return "passwd: 新密码太短（至少 3 个字符）。";
                }
                s.extra.put("pw2", input);
                s.pendingAuth = "passwd:confirm";
                return "再次输入新密码: ";
            }
            if ("confirm".equals(stage)) {
                String first = (String) s.extra.remove("pw2");
                s.pendingAuth = null;
                if (first == null || !first.equals(input)) return "抱歉，两次输入的密码不一致。";
                dao.update("UPDATE user SET password=? WHERE id=?", new Object[]{
                        MD5Util.encode(input), s.uid });
                Core.log("auth", "passwd", s.user + " 修改了密码");
                return "密码已更新。";
            }
            s.pendingAuth = null;
            return null;
        }
        s.pendingAuth = null;
        return null;
    }

    private static void c_w(Core.Session s) { /* 第二次输入提示由返回值传递 */ }

    /* ---------------- 其他 ---------------- */
    static int umask(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.o("0022"); return 0; }
        c.s.env.put("UMASK", a.get(0));
        return 0;
    }

    static int basename(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        String p = a.get(0);
        while (p.endsWith("/") && p.length() > 1) p = p.substring(0, p.length() - 1);
        c.o(Core.baseName(p));
        return 0;
    }

    static int dirname(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        c.o(Core.parentOf(a.get(0)));
        return 0;
    }

    static int realpath(Ctx c, List<String> a) {
        if (a.isEmpty()) return 1;
        String abs = Core.abs(c.s, a.get(0));
        Map<String, Object> n = Core.node(c.s, abs);
        if (n == null) { c.e("realpath: " + a.get(0) + ": 没有那个文件"); return 1; }
        if (Core.isLink(n)) c.o(String.valueOf(n.get("link_target")));
        else c.o(abs);
        return 0;
    }

    static int mktemp(Ctx c, List<String> a) {
        String name = "/tmp/tmp." + java.util.UUID.randomUUID().toString().substring(0, 8);
        String err = Core.write(c.s, name, "");
        if (err != null) { c.e("mktemp: " + err); return 1; }
        c.o(name);
        return 0;
    }

    public static MessageDigest md() throws Exception { return MessageDigest.getInstance("MD5"); }
}
