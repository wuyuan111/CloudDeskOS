package shell;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/** 词法分析：引号 / 变量替换 / 命令替换 / 通配符展开 / 重定向 / 管道切分 */
public class Parser {

    public static class ParsedCmd {
        public List<String> args = new ArrayList<String>();
        public String inFile = null, outFile = null, errFile = null;
        public boolean appendOut = false, appendErr = false, errToOut = false, discard = false;
    }

    public static class EvalException extends RuntimeException {
        public EvalException(String m) { super(m); }
    }

    /* ---------------- 顶层 ; && || 切分，返回 [片段, 其前的连接符] ---------------- */
    public static List<Object[]> splitSequence(String line) {
        List<Object[]> out = new ArrayList<Object[]>();
        StringBuilder cur = new StringBuilder();
        String pendingOp = null;
        char q = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (q != 0) { cur.append(c); if (c == q) q = 0; continue; }
            if (c == '\'' || c == '"') { q = c; cur.append(c); continue; }
            if (c == '\\' && i + 1 < line.length()) { cur.append(c).append(line.charAt(++i)); continue; }
            if (c == ';') { out.add(new Object[]{ cur.toString(), pendingOp }); cur = new StringBuilder(); pendingOp = null; continue; }
            if ((c == '&' || c == '|') && i + 1 < line.length() && line.charAt(i + 1) == c) {
                out.add(new Object[]{ cur.toString(), pendingOp });
                cur = new StringBuilder();
                pendingOp = String.valueOf(c) + c;
                i++; continue;
            }
            cur.append(c);
        }
        out.add(new Object[]{ cur.toString(), pendingOp });
        return out;
    }

    /* ---------------- 管道 | 切分 ---------------- */
    public static List<String> splitPipes(String seg) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        char q = 0;
        for (int i = 0; i < seg.length(); i++) {
            char c = seg.charAt(i);
            if (q != 0) { cur.append(c); if (c == q) q = 0; continue; }
            if (c == '\'' || c == '"') { q = c; cur.append(c); continue; }
            if (c == '\\' && i + 1 < seg.length()) { cur.append(c).append(seg.charAt(++i)); continue; }
            if (c == '|') { out.add(cur.toString()); cur = new StringBuilder(); continue; }
            cur.append(c);
        }
        out.add(cur.toString());
        return out;
    }

    /* ---------------- 单条命令解析：变量/替换/分词/重定向 ---------------- */

    public interface Substituter { String run(String cmd); }

    public static ParsedCmd parse(String seg, Core.Session s, Substituter sub, java.util.function.Function<List<String>, List<String>> glob) {
        String expanded = expandVars(seg, s, sub);
        List<String> raw = tokenize(expanded);
        ParsedCmd p = new ParsedCmd();
        List<String> tmp = new ArrayList<String>();
        for (int i = 0; i < raw.size(); i++) {
            String t = raw.get(i);
            boolean q0 = t.startsWith("\u0001");
            if (q0) t = t.substring(1);
            if (!q0 && (t.equals(">") || t.equals("1>"))) {
                p.outFile = nextPath(raw, ++i); p.appendOut = false;
            } else if (!q0 && (t.equals(">>") || t.equals("1>>"))) {
                p.outFile = nextPath(raw, ++i); p.appendOut = true;
            } else if (!q0 && (t.equals("2>"))) {
                p.errFile = nextPath(raw, ++i); p.appendErr = false;
            } else if (!q0 && (t.equals("2>>"))) {
                p.errFile = nextPath(raw, ++i); p.appendErr = true;
            } else if (!q0 && (t.equals("&>") || t.equals(">ur"))) {
                p.outFile = nextPath(raw, ++i); p.errToOut = true;
            } else if (!q0 && (t.equals("2>&1"))) {
                p.errToOut = true;
            } else if (!q0 && (t.equals("<"))) {
                p.inFile = nextPath(raw, ++i);
            } else if (!q0 && (t.equals("2>/dev/null") || t.equals("2>>/dev/null"))) {
                p.discard = true;
            } else if (!q0 && (t.startsWith("2>>"))) {
                p.errFile = t.substring(3); p.appendErr = true;
            } else if (!q0 && (t.startsWith("2>"))) {
                p.errFile = t.substring(2); p.appendErr = false;
            } else if (!q0 && (t.startsWith(">>"))) {
                p.outFile = t.substring(2); p.appendOut = true;
            } else if (!q0 && (t.startsWith(">/dev/null"))) {
                p.discard = true;
            } else if (!q0 && (t.startsWith(">") && t.length() > 1)) {
                p.outFile = t.substring(1); p.appendOut = false;
            } else {
                if (t.equals("/dev/null") && p.outFile != null && p.outFile.equals("/dev/null")) { p.discard = true; continue; }
                tmp.add(q0 ? "\u0001" + t : t);
            }
        }
        p.args = glob == null ? tmp : glob.apply(tmp);
        return p;
    }

    private static String nextPath(List<String> raw, int i) {
        if (i >= raw.size()) throw new EvalException("语法错误：重定向缺少文件名");
        String t = raw.get(i);
        return t.startsWith("") ? t.substring(1) : t;
    }

    /* ---------------- 变量与命令替换 ---------------- */
    public static String expandVars(String text, Core.Session s, Substituter sub) {
        StringBuilder b = new StringBuilder();
        char q = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (q == 0 && (c == '\'' || c == '"')) { q = c; b.append(c); continue; }
            if (q == '\'') { b.append(c); if (c == '\'') q = 0; continue; }
            if (c == '\\' && i + 1 < text.length() && "$`\"\\\\".indexOf(text.charAt(i + 1)) >= 0) {
                b.append(text.charAt(++i)); continue;
            }
            if (c == '`') {
                int j = text.indexOf('`', i + 1);
                if (j > i && sub != null) { b.append(sub.run(text.substring(i + 1, j))); i = j; continue; }
            }
            if (c == '$') {
                if (i + 1 < text.length() && text.charAt(i + 1) == '(') {
                    int depth = 1, j = i + 2;
                    while (j < text.length() && depth > 0) {
                        if (text.charAt(j) == '(') depth++;
                        else if (text.charAt(j) == ')') depth--;
                        if (depth == 0) break;
                        j++;
                    }
                    if (depth == 0 && sub != null) { b.append(sub.run(text.substring(i + 2, j))); i = j; continue; }
                }
                if (i + 1 < text.length() && text.charAt(i + 1) == '{') {
                    int j = text.indexOf('}', i + 2);
                    if (j > i) { b.append(lookup(s, text.substring(i + 2, j))); i = j; continue; }
                }
                int j = i + 1;
                if (j < text.length() && (text.charAt(j) == '?' || text.charAt(j) == '#' || text.charAt(j) == '$' || Character.isDigit(text.charAt(j)))) {
                    String k = String.valueOf(text.charAt(j));
                    b.append(lookup(s, k)); i = j; continue;
                }
                while (j < text.length() && (Character.isLetterOrDigit(text.charAt(j)) || text.charAt(j) == '_')) j++;
                if (j > i + 1) { b.append(lookup(s, text.substring(i + 1, j))); i = j - 1; continue; }
            }
            b.append(c);
        }
        return b.toString();
    }

    private static String lookup(Core.Session s, String key) {
        if (key.equals("?")) return String.valueOf(s.lastStatus);
        if (key.equals("$")) return String.valueOf(1000 + s.uid);
        if (key.equals("#")) return "0";
        if (key.equals("USER")) return s.user;
        if (key.equals("HOME")) return s.home();
        if (key.equals("PWD")) return Core.homeRel(s, absOf(s));
        if (key.equals("SHELL")) return "/bin/bash";
        if (key.equals("HOSTNAME")) return Core.kv("hostname", "cloudos");
        if (key.equals("PATH")) return s.env.containsKey("PATH") ? s.env.get("PATH") : "/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin";
        return s.env.containsKey(key) ? s.env.get(key) : "";
    }

    public static String absOf(Core.Session s) {
        return Core.abs(s, String.join("/", s.cwd).isEmpty() ? "/" : "/" + String.join("/", s.cwd));
    }

    /* ---------------- 分词（保留引号信息由 expand 已处理） ---------------- */
    static List<String> tokenize(String text) {
        List<String> out = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        char q = 0;
        boolean has = false;
        boolean quoted = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (q != 0) {
                if (c == q) { q = 0; continue; }
                if (q == '"' && c == '\\' && i + 1 < text.length() && "\"$`\\\\".indexOf(text.charAt(i + 1)) >= 0) { cur.append(text.charAt(++i)); continue; }
                cur.append(c); continue;
            }
            if (c == '\'' || c == '"') { q = c; has = true; quoted = true; continue; }
            if (c == '\\' && i + 1 < text.length()) { cur.append(text.charAt(++i)); has = true; continue; }
            if (c == ' ' || c == '\t') {
                if (has || cur.length() > 0) {
                    out.add((quoted ? "\u0001" : "") + cur.toString());
                    cur = new StringBuilder(); has = false; quoted = false;
                }
                continue;
            }
            cur.append(c); has = true;
        }
        if (has || cur.length() > 0) out.add((quoted ? "\u0001" : "") + cur.toString());
        return out;
    }

    /* ---------------- 通配符展开 ---------------- */
    public static List<String> glob(Core.Session s, List<String> args) {
        List<String> out = new ArrayList<String>();
        for (String a : args) {
            if (a.startsWith("")) { out.add(a.substring(1)); continue; }
            boolean quoted = a.contains("*") || a.contains("?") || (a.contains("[") && a.contains("]"));
            if (!quoted) { out.add(a); continue; }
            String dirPart = a.contains("/") ? a.substring(0, a.lastIndexOf('/') + 1) : "";
            String pattern = a.substring(dirPart.length());
            List<String> files = new ArrayList<String>();
            String dirAbs = dirPart.isEmpty() ? Core.abs(s, ".") : Core.abs(s, dirPart.isEmpty() ? "." : dirPart);
            List<Map<String, Object>> kids = Core.kids(s, dirAbs);
            for (Map<String, Object> k : kids) {
                String name = String.valueOf(k.get("name"));
                if (name.startsWith(".") && !pattern.startsWith(".")) continue;
                if (matches(name, pattern)) files.add(dirPart + name);
            }
            if (files.isEmpty()) out.add(a);
            else {
                java.util.Collections.sort(files);
                out.addAll(files);
            }
        }
        return out;
    }

    /** * ? [abc] [a-z] 通配 */
    public static boolean matches(String name, String pat) {
        return mat(name, 0, pat, 0);
    }

    private static boolean mat(String n, int ni, String p, int pi) {
        if (pi >= p.length()) return ni >= n.length();
        char c = p.charAt(pi);
        if (c == '*') {
            for (int k = ni; k <= n.length(); k++) if (mat(n, k, p, pi + 1)) return true;
            return false;
        }
        if (ni >= n.length()) return false;
        if (c == '?') return mat(n, ni + 1, p, pi + 1);
        if (c == '[') {
            int j = p.indexOf(']', pi + 1);
            if (j < 0) return n.charAt(ni) == c && mat(n, ni + 1, p, pi + 1);
            boolean neg = pi + 1 < p.length() && (p.charAt(pi + 1) == '!' || p.charAt(pi + 1) == '^');
            int st = neg ? pi + 2 : pi + 1;
            boolean hit = false;
            for (int k = st; k < j; k++) {
                if (k + 2 < j && p.charAt(k + 1) == '-') {
                    if (n.charAt(ni) >= p.charAt(k) && n.charAt(ni) <= p.charAt(k + 2)) hit = true;
                    k += 2;
                } else if (n.charAt(ni) == p.charAt(k)) hit = true;
            }
            if (neg) hit = !hit;
            return hit && mat(n, ni + 1, p, j + 1);
        }
        return n.charAt(ni) == c && mat(n, ni + 1, p, pi + 1);
    }
}
