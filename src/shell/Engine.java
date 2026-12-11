package shell;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import shell.Parser.ParsedCmd;

/** Shell 引擎：管道 / 重定向 / heredoc / 命令链 / 脚本执行 */
public class Engine {

    public interface ShellCmd { int run(Ctx ctx, List<String> args) throws Exception; }

    public static class Ctx {
        public Core.Session s;
        public StringBuilder out = new StringBuilder();
        public StringBuilder err = new StringBuilder();
        public String stdin = "";
        public Engine eng;
        public int histDepth = 0;   // history 展开嵌套深度（防递归）
        public void o(String line) { out.append(line).append('\n'); }
        public void w(String str) { out.append(str); }
        public void e(String msg) { err.append(msg).append('\n'); }
        public String a(String p) { return Core.abs(s, p); }
    }

    public static final Map<String, ShellCmd> CMDS = new HashMap<String, ShellCmd>();
    public static final Map<String, String> MAN = new LinkedHashMap<String, String>();

    public static void reg(String name, ShellCmd c, String man) {
        CMDS.put(name, c);
        if (man != null) MAN.put(name, man);
    }

    public static void regAlias(String alias, String target) { ALIAS_DEFAULT.put(alias, target); }
    public static final Map<String, String> ALIAS_DEFAULT = new LinkedHashMap<String, String>();

    static {
        CmdBasic.init(); CmdFiles.init(); CmdText.init(); CmdSys.init(); CmdNet.init(); CmdPkg.init(); CmdDev.init();
    }

    /** 执行一整行（含 ; && ||），返回合并后的 stdout。exit 标志写入 s.extra */
    public String runLine(Core.Session s, String line) {
        StringBuilder all = new StringBuilder();
        if (line.trim().isEmpty()) { s.lastStatus = 0; return ""; }
        java.util.List<Object[]> seq = Parser.splitSequence(line);
        int status = 0;                                   /* 上一段命令的退出码 */
        for (Object[] item : seq) {
            String seg = ((String) item[0]).trim();
            String op = (String) item[1];                 /* 本段命令“之前”的连接符 */
            if ("&&".equals(op) && status != 0) continue; /* 上一段失败 → 跳过 */
            if ("||".equals(op) && status == 0) continue; /* 上一段成功 → 跳过 */
            if (seg.isEmpty()) continue;
            StringBuilder o = new StringBuilder(), e = new StringBuilder();
            status = runPipeline(s, seg, o, e);
            all.append(o);                                /* 错误流已由 applyRedirect 并入 o */
            s.lastStatus = status;
        }
        return all.toString();
    }

    /** 管道执行 */
    public int runPipeline(Core.Session s, String seg, StringBuilder out, StringBuilder err) {
        // heredoc
        String stdinText = null;
        java.util.regex.Matcher hm = java.util.regex.Pattern
                .compile("<<\\s*['\"]?(\\w+)['\"]?\\s*$").matcher(seg);
        if (hm.find()) {
            throw new Parser.EvalException("heredoc 需通过交互终端逐行输入");
        }
        List<String> parts = Parser.splitPipes(seg);
        String carry = stdinText;
        int status = 0;
        ParsedCmd last = null;
        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i).trim();
            if (part.isEmpty()) continue;
            ParsedCmd p = Parser.parse(part, s,
                    cmd -> runLine(s, cmd).trim(),
                    g -> Parser.glob(s, g));
            if (p.args.isEmpty()) continue;
            Ctx ctx = new Ctx();
            ctx.s = s; ctx.eng = this; ctx.stdin = carry == null ? "" : carry;
            String alias = s.aliases.get(p.args.get(0));
            if (alias == null) alias = ALIAS_DEFAULT.get(p.args.get(0));
            if (alias != null) {
                List<String> rest = new ArrayList<String>(p.args.subList(1, p.args.size()));
                ParsedCmd p2 = Parser.parse(alias + " " + joinArgs(rest), s, null, g -> g);
                p.args = p2.args;
            }
            last = p;
            status = dispatch(ctx, p);
            carry = ctx.out.toString();
            err.append(ctx.err);
            if (status != 0 && i < parts.size() - 1) { /* 管道中间失败仍继续，取最后状态 */ }
        }
        if (last != null) applyRedirect(s, last, carry, err, out);
        return status;
    }

    private static String joinArgs(List<String> xs) {
        StringBuilder b = new StringBuilder();
        for (String x : xs) b.append(quote(x)).append(' ');
        return b.toString().trim();
    }

    private static String quote(String x) {
        if (x.contains(" ") || x.contains("'") || x.contains("\"") || x.contains("*") || x.contains("?")) {
            return "'" + x.replace("'", "'\\''") + "'";
        }
        return x;
    }

    void applyRedirect(Core.Session s, ParsedCmd p, String stdout, StringBuilder err, StringBuilder finalOut) {
        try {
            if (p.inFile != null) { /* 已在命令内处理（cat 等），此处忽略 */ }
            String o = stdout == null ? "" : stdout;
            /* 2>&1 / &> ：错误流先并入标准输出，再一起重定向 */
            if (p.errToOut && err.length() > 0) {
                o = o + err.toString();
                err.setLength(0);
            }
            if (p.outFile != null) {
                String abs = Core.abs(s, p.outFile);
                String e2 = p.discard || abs.equals("/dev/null") ? null :
                        (p.appendOut ? Core.append(s, abs, o) : Core.write(s, abs, o));
                if (e2 != null) err.append(p.outFile).append(": ").append(e2).append('\n');
            } else {
                finalOut.append(o);
            }
            if (p.errFile != null) {
                String abs = Core.abs(s, p.errFile);
                String e2 = abs.equals("/dev/null") ? null :
                        (p.appendErr ? Core.append(s, abs, err.toString()) : Core.write(s, abs, err.toString()));
                if (e2 != null) finalOut.append(p.errFile).append(": ").append(e2).append('\n');
            } else {
                finalOut.append(err);
            }
        } catch (Exception ex) {
            finalOut.append(ex.getMessage()).append('\n');
        }
    }

    /** 分发到具体命令 */
    int dispatch(Ctx ctx, ParsedCmd p) {
        String name = p.args.get(0);
        // ./脚本 或 ./可执行
        if (name.startsWith("./")) {
            try { return CmdDev.execFile(ctx, name, p.args); } catch (Exception ex) {
                ctx.e("bash: " + name + ": 执行出错: " + ex.getMessage()); return 126;
            }
        }
        // history 展开 !! / !n
        if (name.startsWith("!")) {
            String h = histExpand(ctx.s, name);
            if (h == null) { ctx.e("bash: " + name + ": 事件未找到"); return 1; }
            /* 防递归：展开结果若还是 history 引用指令，直接拒绝 */
            String expanded = h + restArgs(p.args);
            String firstWord = expanded.trim().split("\\s+")[0];
            if (firstWord.startsWith("!")) {
                ctx.e("bash: " + name + ": 历史展开不能引用自身");
                return 1;
            }
            if (++ctx.histDepth > 8) { ctx.histDepth = 0; ctx.e("bash: 历史展开层数过深"); return 1; }
            try {
                /* 输出必须写回真实 ctx.out，不能用临时 StringBuilder 丢弃 */
                return runPipeline(ctx.s, expanded, ctx.out, ctx.err);
            } finally { ctx.histDepth = 0; }
        }
        if (name.equals("sudo")) {
            return sudoExec(ctx, p.args);
        }
        ShellCmd c = CMDS.get(name);
        if (c == null) {
            String bin = "/usr/bin/" + name;
            if (Core.node(ctx.s, bin) != null || Core.node(ctx.s, "/bin/" + name) != null) {
                // 安装的假包提供的可执行文件
                ctx.e(name + ": 本环境未实现该程序的完整功能");
                return 1;
            }
            ctx.e(name + ": 未找到命令");
            ctx.e("输入 help 查看可用命令。");
            return 127;
        }
        try {
            return c.run(ctx, p.args.subList(1, p.args.size()));
        } catch (Parser.EvalException ex) {
            ctx.e(ex.getMessage());
            return 2;
        } catch (Exception ex) {
            ctx.e(name + ": 执行出错: " + ex.getMessage());
            return 1;
        }
    }

    private static StringBuilder newOut(Ctx ctx) { return new StringBuilder(); }

    private static String restArgs(List<String> args) {
        if (args.size() <= 1) return "";
        return " " + joinArgs(args.subList(1, args.size()));
    }

    String histExpand(Core.Session s, String tok) {
        List<String> h = s.history;
        /* 调用方在把当前命令行加入 history 之后才执行，所以最后一条通常就是 "!!" 本身。
           从倒数第二条往前找第一条不含历史引用指令的命令。 */
        int last = h.size() - 1;
        while (last >= 0 && h.get(last).trim().startsWith("!")) last--;
        if (tok.equals("!!")) {
            return last < 0 ? null : h.get(last);
        }
        String digits = tok.substring(1);
        if (digits.matches("\\d+")) {
            int n = Integer.parseInt(digits);
            if (n >= 1 && n <= h.size()) {
                String cand = h.get(n - 1);
                /* 指向的也是 "!" 指令则拒绝，避免间接递归 */
                if (cand.trim().startsWith("!")) return null;
                return cand;
            }
        }
        return null;
    }

    private int sudoExec(Ctx ctx, List<String> args) {
        Core.Session s = ctx.s;
        if (args.size() == 1) { ctx.e("用法: sudo <命令>"); return 1; }
        if (args.get(1).equals("-l")) {
            ctx.o("用户 " + s.user + " 可以在 cloudos 上运行以下命令：");
            ctx.o("    (ALL : ALL) ALL");
            ctx.o("（教学环境：sudo 免密）");
            return 0;
        }
        if (args.get(1).equals("-i") || args.get(1).equals("su")) {
            ctx.w("已切换为 root 用户（教学环境免密 sudo）。\n");
            s.env.put("USER", "root");
            return 0;
        }
        Core.log("auth", "sudo", s.user + " : TTY=pts/0 ; PWD=" + Parser.absOf(s) + " ; " + joinArgs(args.subList(1, args.size())));
        boolean prev = s.sudoOk;
        s.sudoOk = true;
        try {
            return runPipeline(s, joinArgs(args.subList(1, args.size())), ctx.out, ctx.err);
        } finally {
            s.sudoOk = prev;
        }
    }

    /* ================= 脚本执行 ================= */

    public int runScript(Core.Session s, String content, StringBuilder out, StringBuilder err) {
        List<String> lines = new ArrayList<String>();
        for (String l : content.replace("\r\n", "\n").split("\n", -1)) lines.add(l);
        boolean setE = false;
        int status = 0;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i).trim();
            if (raw.isEmpty() || raw.startsWith("#")) continue;
            if (raw.equals("set -e")) { setE = true; continue; }
            if (raw.equals("set -u") || raw.equals("set -x")) continue;
            String line = raw;
            // for var in list ; do ... done
            if (line.matches("for\\s+\\w+\\s+in\\s+.*;\\s*do.*") || line.startsWith("for ") && line.contains(" do ")) {
                int[] span = findBlock(lines, i, "do", "done");
                if (span != null) {
                    status = runFor(s, line, lines, span, out, err);
                    i = span[1];
                    if (setE && status != 0) break;
                    continue;
                }
            }
            if (line.startsWith("if ")) {
                int[] span = findBlock(lines, i, "then", "fi");
                if (span != null) {
                    status = runIf(s, line, lines, span, out, err);
                    i = span[1];
                    if (setE && status != 0) break;
                    continue;
                }
            }
            status = execForScript(s, line, out, err);
            if (setE && status != 0) break;
        }
        return status;
    }

    private int execForScript(Core.Session s, String line, StringBuilder out, StringBuilder err) {
        // 变量赋值
        if (line.matches("[A-Za-z_]\\w*=.*") && !line.contains("==")) {
            int eq = line.indexOf('=');
            String k = line.substring(0, eq), v = line.substring(eq + 1);
            s.env.put(k, stripQ(v));
            return 0;
        }
        return runPipeline(s, line, out, err);
    }

    private static String stripQ(String v) {
        v = v.trim();
        if (v.length() >= 2 && ((v.startsWith("\"") && v.endsWith("\"")) || (v.startsWith("'") && v.endsWith("'"))))
            return v.substring(1, v.length() - 1);
        return v;
    }

    private int[] findBlock(List<String> lines, int start, String open, String close) {
        int depth = 0;
        for (int i = start; i < lines.size(); i++) {
            String l = lines.get(i).trim();
            if (l.endsWith(open + ";") || l.endsWith(open)) depth++;
            if (l.endsWith(close)) { depth--; if (depth == 0) return new int[]{ start, i }; }
        }
        return null;
    }

    private int runFor(Core.Session s, String head, List<String> lines, int[] span, StringBuilder out, StringBuilder err) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("for\\s+(\\w+)\\s+in\\s+(.*?)\\s*;?\\s*do.*").matcher(head);
        if (!m.matches()) { err.append("语法错误\n"); return 2; }
        String var = m.group(1);
        String listExpr = m.group(2);
        List<String> items = Parser.tokenize(Parser.expandVars(listExpr, s, c -> runLine(s, c).trim()));
        items = Parser.glob(s, items);
        StringBuilder body = new StringBuilder();
        for (int i = span[0] + 1; i < span[1]; i++) body.append(lines.get(i)).append('\n');
        int status = 0;
        for (String it : items) {
            s.env.put(var, it);
            for (String bl : body.toString().split("\n")) {
                if (bl.trim().isEmpty()) continue;
                status = execForScript(s, bl.trim(), out, err);
            }
        }
        return status;
    }

    private int runIf(Core.Session s, String head, List<String> lines, int[] span, StringBuilder out, StringBuilder err) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("if\\s+(.*?)\\s*;?\\s*then.*").matcher(head);
        if (!m.matches()) { err.append("语法错误\n"); return 2; }
        StringBuilder cond = new StringBuilder(), then = new StringBuilder(), els = new StringBuilder();
        StringBuilder cur = cond;
        for (int i = span[0] + 1; i < span[1]; i++) {
            String l = lines.get(i).trim();
            if (l.equals("else")) { cur = els; continue; }
            cur.append(l).append('\n');
        }
        StringBuilder condOut = new StringBuilder(), condErr = new StringBuilder();
        int st = runPipeline(s, m.group(1), condOut, condErr);
        StringBuilder target = st == 0 ? then : els;
        int status = st;
        for (String l2 : target.toString().split("\\n")) {
            if (l2.trim().isEmpty()) continue;
            status = execForScript(s, l2.trim(), out, err);
        }
        return status;
    }

    /** 命令是否可用（Tab 补全用） */
    public List<String> allCmdNames() {
        List<String> names = new ArrayList<String>(CMDS.keySet());
        java.util.Collections.sort(names);
        return names;
    }
}
