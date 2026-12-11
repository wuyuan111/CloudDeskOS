package shell;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dao.BaseDao;
import shell.Engine.Ctx;

/** 文本处理：grep / sed / awk / sort / uniq / cut / tr / diff ... */
public class CmdText {

    static BaseDao dao = Core.dao;

    public static void init() {
        Engine.reg("grep", CmdText::grep, "文本搜索 (-i -n -v -r -w -c -l -A -B -C -E -q)");
        Engine.reg("egrep", CmdText::grep, "同 grep -E");
        Engine.reg("sed", CmdText::sed, "流编辑器: sed 's/old/new/g' [-i] [-n] 文件");
        Engine.reg("awk", CmdText::awk, "按列处理: awk '{print $1}' [-F:] 文件");
        Engine.reg("sort", CmdText::sortCmd, "排序 (-n -r -u -k -t)");
        Engine.reg("uniq", CmdText::uniq, "去重（-c 统计次数）");
        Engine.reg("cut", CmdText::cut, "按列切分 (-d: -f1 / -c1-10)");
        Engine.reg("tr", CmdText::tr, "字符替换 (-d -s)");
        Engine.reg("paste", CmdText::paste, "按行合并文件");
        Engine.reg("join", CmdText::join, "按相同字段连接");
        Engine.reg("diff", CmdText::diff, "比较文件差异 (-u 统一格式)");
        Engine.reg("comm", CmdText::comm, "对比已排序文件的交集/差集");
        Engine.reg("tee", CmdText::tee, "输出并写入文件 (-a 追加)");
        Engine.reg("xargs", CmdText::xargs, "把管道输入转成参数");
        Engine.reg("strings", CmdText::strings, "提取可打印字符串");
        Engine.reg("od", CmdText::od, "八进制/字符转储 (-c)");
        Engine.reg("hexdump", CmdText::od, "十六进制转储 (-C)");
        Engine.reg("md5sum", CmdText::sumCmd, "MD5 校验和");
        Engine.reg("sha256sum", CmdText::sumCmd, "SHA-256 校验和");
        Engine.reg("base64", CmdText::base64Cmd, "base64 编解码 (-d)");
        Engine.reg("rev", CmdText::rev, "反转每行字符");
    }

    /* ---------------- grep ---------------- */
    static List<String[]> loadLines(Ctx c, String file, int[] rc) {
        List<String[]> out = new ArrayList<String[]>();
        if (file == null) {
            String text = c.stdin.replace("\r\n", "\n");
            if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
            for (String l : text.split("\n", -1)) out.add(new String[]{ "", l });
            return out;
        }
        String abs = c.a(file);
        List<String> all = new ArrayList<String>();
        Map<String, Object> n = Core.node(c.s, abs);
        if (n != null && "d".equals(String.valueOf(n.get("type")))) {
            List<String> paths = new ArrayList<String>();
            Core.walkAll(c.s, abs, paths);
            java.util.Collections.sort(paths);
            for (String p : paths) {
                Map<String, Object> k = Core.node(c.s, p);
                if (k == null || "d".equals(String.valueOf(k.get("type")))) continue;
                if (k.get("path") != null) continue;
                String ct = String.valueOf(k.get("content") == null ? "" : k.get("content"));
                for (String l : ct.replace("\r\n", "\n").split("\n")) out.add(new String[]{ Core.homeRel(c.s, p), l });
            }
            return out;
        }
        StringBuilder bin = new StringBuilder();
        String t = Core.read(c.s, abs, bin);
        if (!Core.canRead(c.s, abs)) { c.e(file + ": 权限不够（请用 sudo）"); rc[0] = 2; return out; }
        if (t == null && bin.length() == 0) { c.e("grep: " + file + ": 没有那个文件或目录"); rc[0] = 2; return out; }
        String text = (t == null ? "" : t).replace("\r\n", "\n");
        if (text.endsWith("\n")) text = text.substring(0, text.length() - 1);
        for (String l : text.split("\n", -1)) out.add(new String[]{ file, l });
        return out;
    }

    static int grep(Ctx c, List<String> a) {
        boolean ig = false, num = false, inv = false, rec = false, word = false, count = false, listOnly = false, quiet = false, ere = false, fixed = false, noName = a.get(0).equals("egrep");
        int after = 0, before = 0;
        String pat = null;
        List<String> files = new ArrayList<String>();
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.startsWith("--")) continue;
            if (x.startsWith("-") && x.length() > 1 && !x.matches("-\\d+")) {
                for (char ch : x.substring(1).toCharArray()) {
                    if (ch == 'i') ig = true; else if (ch == 'n') num = true;
                    else if (ch == 'v') inv = true; else if (ch == 'r') rec = true;
                    else if (ch == 'w') word = true; else if (ch == 'c') count = true;
                    else if (ch == 'l') listOnly = true; else if (ch == 'q') quiet = true;
                    else if (ch == 'E') ere = true; else if (ch == 'F') fixed = true;
                    else if (ch == 'H') noName = false; else if (ch == 'h') noName = true;
                    else if (ch == 'A' || ch == 'B' || ch == 'C') {
                        int n = 1;
                        if (i + 1 < a.size() && a.get(i + 1).matches("\\d+")) n = Integer.parseInt(a.get(++i));
                        if (ch == 'A') after = n;
                        else if (ch == 'B') before = n;
                        else { after = n; before = n; }
                    }
                }
                continue;
            }
            if (pat == null) pat = x;
            else files.add(x);
        }
        if (pat == null) { c.e("用法: grep <关键词> <文件...>"); return 2; }
        int[] rc = { 0 };
        Pattern p;
        try {
            String f = fixed ? "\\Q" + pat + "\\E" : pat;
            p = Pattern.compile(ere || noName ? f : f, ig ? Pattern.CASE_INSENSITIVE : 0);
        } catch (Exception e) { c.e("grep: 无效的正则表达式"); return 2; }
        List<String[]> data = new ArrayList<String[]>();
        if (files.isEmpty() || rec) {
            if (rec) {
                String start = files.isEmpty() ? "." : files.get(0);
                data = loadLines(c, start, rc);
            } else {
                data = loadLines(c, null, rc);
            }
        } else {
            for (String f : files) data.addAll(loadLines(c, f, rc));
        }
        if (rc[0] != 0) return rc[0];
        int total = 0;
        java.util.LinkedHashMap<String, Integer> perFile = new java.util.LinkedHashMap<String, Integer>();
        List<String> hits = new ArrayList<String>();
        for (int i = 0; i < data.size(); i++) {
            String line = data.get(i)[1];
            boolean m = word
                    ? Pattern.compile(ig ? "(?i)\\b" + Pattern.quote(pat) + "\\b" : "\\b" + Pattern.quote(pat) + "\\b").matcher(line).find()
                    : p.matcher(line).find();
            if (inv) m = !m;
            if (!m) continue;
            total++;
            String fn = data.get(i)[0];
            perFile.merge(fn, 1, Integer::sum);
            if (!count && !listOnly && !quiet) {
                String prefix = (fn.isEmpty() || noName || files.size() == 1 && !rec ? "" : fn + ":")
                        + (num ? (i + 1) + ":" : "");
                hits.add(prefix + line);
                // 上下文行
                for (int k = Math.max(0, i - before); k < i; k++) hits.add((num ? (k + 1) + "-" : "-") + data.get(k)[1]);
                for (int k = i + 1; k <= Math.min(data.size() - 1, i + after); k++) hits.add((num ? (k + 1) + "-" : "-") + data.get(k)[1]);
            }
        }
        if (quiet) return total > 0 ? 0 : 1;
        if (listOnly) {
            for (String f : perFile.keySet()) c.o(f);
            return perFile.isEmpty() ? 1 : 0;
        }
        if (count) {
            if (perFile.size() > 1 || rec) for (java.util.Map.Entry<String, Integer> e : perFile.entrySet()) c.o(e.getKey() + ":" + e.getValue());
            else c.o(String.valueOf(total));
            return total == 0 ? 1 : 0;
        }
        for (String h : hits) c.o(h);
        return total == 0 ? 1 : 0;
    }

    /* ---------------- sed ---------------- */
    static int sed(Ctx c, List<String> a) {
        boolean inPlace = false, quiet = false, backup = false;
        List<String> exprs = new ArrayList<String>();
        String file = null;
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.equals("-i")) { inPlace = true; continue; }
            if (x.equals("-i.bak")) { inPlace = true; backup = true; continue; }
            if (x.equals("-n")) { quiet = true; continue; }
            if (x.equals("-e")) { exprs.add(a.get(++i)); continue; }
            if (x.startsWith("-")) continue;
            if (exprs.isEmpty()) exprs.add(x);
            else file = x;
        }
        if (exprs.isEmpty()) { c.e("用法: sed 's/old/new/g' 文件"); return 2; }
        int[] rc = { 0 };
        List<String[]> data = loadLines(c, file, rc);
        if (rc[0] != 0) return rc[0];
        List<String> lines = new ArrayList<String>();
        for (String[] d : data) lines.add(d[1]);
        StringBuilder output = new StringBuilder();
        try {
            applySed(exprs, lines, quiet, output);
        } catch (Exception e) { c.e("sed: " + e.getMessage()); return 2; }
        String result = output.toString();
        if (inPlace) {
            if (file == null) { c.e("sed: -i 需要指定文件"); return 2; }
            String abs = c.a(file);
            if (backup) {
                String bak = Core.read(c.s, abs, null);
                if (bak != null) Core.write(c.s, abs + ".bak", bak);
            }
            String err = Core.write(c.s, abs, result);
            if (err != null) { c.e("sed: " + err); return 1; }
        } else {
            c.w(result);
        }
        return 0;
    }

    static void applySed(List<String> exprs, List<String> lines, boolean quiet, StringBuilder out) throws Exception {
        for (String expr : exprs) {
            lines = sedOne(expr, lines, quiet, out);
        }
        if (lines != null) for (String l : lines) out.append(l).append('\n');
    }

    static List<String> sedOne(String expr, List<String> lines, boolean quiet, StringBuilder out) throws Exception {
        // 打印区间: '5,10p'  '/pat/p'  '5p'
        Matcher mp = Pattern.compile("^(?:'(.*))?['\"]?(\\d+|\\$)?(,(\\d+|\\$))?p['\"]?$").matcher(expr);
        Matcher mn = Pattern.compile("^(['\"]?)(\\d+),(\\d+)(\\+)p['\"]?$").matcher(expr);
        java.util.regex.Matcher range = java.util.regex.Pattern.compile("^'?\"?(\\d+),(\\d+)p'?\"?$").matcher(expr);
        java.util.regex.Matcher patp = java.util.regex.Pattern.compile("^'?\"?/(.+)/p'?\"?$").matcher(expr);
        java.util.regex.Matcher single = java.util.regex.Pattern.compile("^'?\"?(\\d+)p'?\"?$").matcher(expr);
        java.util.regex.Matcher del = java.util.regex.Pattern.compile("^'?\"?(?:/(.+)/|(\\d+))d'?\"?$").matcher(expr);
        java.util.regex.Matcher ins = java.util.regex.Pattern.compile("^'?\"?(?:1i|\\\\i)'?\\\\?(.*)$").matcher(expr);
        java.util.regex.Matcher app = java.util.regex.Pattern.compile("^'?\"?\\\\?\\$a'?\\\\?(.*)$").matcher(expr);

        if (expr.contains("s")) {
            char sep = '/';
            int st = expr.indexOf('s');
            String body = expr.substring(st + 1, expr.length());
            if (body.length() > 0) sep = body.charAt(0);
            String[] parts = splitBy(body.substring(1), sep);
            if (parts.length < 2) throw new Exception("替换表达式错误");
            String old = parts[0], nw = parts[1], flags = parts.length > 2 ? parts[2] : "";
            boolean global = flags.contains("g");
            List<String> res = new ArrayList<String>();
            for (String l : lines) {
                if (global) res.add(l.replace(old, nw));
                else res.add(l.replaceFirst(Pattern.quote(old), Matcher.quoteReplacement(nw)));
            }
            return res;
        }
        if (range.matches()) {
            int s = Integer.parseInt(range.group(1)), e = Integer.parseInt(range.group(2));
            StringBuilder b = new StringBuilder();
            for (int i = s - 1; i < Math.min(e, lines.size()); i++) b.append(lines.get(i)).append('\n');
            out.setLength(0);
            out.append(b);
            return null;
        }
        if (patp.matches()) {
            Pattern p = Pattern.compile(patp.group(1));
            StringBuilder b = new StringBuilder();
            for (String l : lines) if (p.matcher(l).find()) b.append(l).append('\n');
            out.setLength(0);
            out.append(b);
            return null;
        }
        if (single.matches()) {
            int i = Integer.parseInt(single.group(1)) - 1;
            if (i >= 0 && i < lines.size()) { out.setLength(0); out.append(lines.get(i)).append('\n'); }
            return null;
        }
        if (del.matches()) {
            List<String> res = new ArrayList<String>();
            if (del.group(1) != null) {
                Pattern p = Pattern.compile(del.group(1));
                for (String l : lines) if (!p.matcher(l).find()) res.add(l);
            } else {
                int skip = Integer.parseInt(del.group(2)) - 1;
                for (int i = 0; i < lines.size(); i++) if (i != skip) res.add(lines.get(i));
            }
            return res;
        }
        if (ins.matches()) {
            List<String> res = new ArrayList<String>();
            res.add(ins.group(1).replace("\\n", "\n"));
            res.addAll(lines);
            return res;
        }
        if (app.matches()) {
            List<String> res = new ArrayList<String>(lines);
            res.add(app.group(1));
            return res;
        }
        throw new Exception("不支持的表达式: " + expr);
    }

    static String[] splitBy(String s, char sep) {
        List<String> parts = new ArrayList<String>();
        StringBuilder cur = new StringBuilder();
        boolean inClass = false;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '[') inClass = true;
            if (ch == ']') inClass = false;
            if (ch == sep && !inClass && (i == 0 || s.charAt(i - 1) != '\\')) { parts.add(cur.toString()); cur = new StringBuilder(); continue; }
            cur.append(ch);
        }
        parts.add(cur.toString());
        return parts.toArray(new String[0]);
    }

    /* ---------------- awk ---------------- */
    static int awk(Ctx c, List<String> a) {
        String fs = null, ofs = " ", prog = null;
        String file = null;
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.equals("-F")) fs = a.get(++i);
            else if (x.equals("-v")) i++;
            else if (x.startsWith("-")) continue;
            else if (prog == null) prog = x;
            else file = x;
        }
        if (prog == null) { c.e("用法: awk '{print $1}' 文件"); return 2; }
        int[] rc = { 0 };
        List<String[]> data = loadLines(c, file, rc);
        if (rc[0] != 0) return rc[0];

        java.util.regex.Matcher beginSum = Pattern.compile("BEGIN\\{.*\\}.*\\{(sum|cnt)\\+=\\$(\\d+).*END\\{.*print.*\\}").matcher(prog.replace(" ", ""));
        String sumVar = null; int sumField = -1; boolean avg = false;
        Matcher m = Pattern.compile("\\{(sum|cnt)\\+=\\$(\\d+)\\}.*END\\{print\\s*(sum/NR|sum|cnt)\\}?").matcher(prog.replace(" ", ""));
        if (m.find()) { sumVar = m.group(3); sumField = Integer.parseInt(m.group(2)); }
        Matcher simple = Pattern.compile("\\{print\\s+(.*?)\\}").matcher(prog);

        if (sumVar != null) {
            double sum = 0; long cnt = 0;
            for (String[] d : data) {
                String[] fl = splitFields(d[1], fs);
                if (sumField <= fl.length) { sum += toNum(fl[sumField - 1]); cnt++; }
            }
            if (sumVar.contains("/NR")) c.o(cnt == 0 ? "0" : String.valueOf(sum / cnt));
            else c.o(String.valueOf(sum));
            return 0;
        }
        String printExpr = null;
        if (simple.find()) printExpr = simple.group(1).trim();
        String cond = null;
        Matcher condM = Pattern.compile("^\\$?(\\w+)(==|>=|<=|>|<)(\\S+)$").matcher(prog.replace(" ", "").replace("{print}", "").replace("{print $0}", ""));
        // 条件（NR==5 / NR范围 / $n>值 / length($0)>80）
        java.util.function.Predicate<int[]> dummy = null;
        String condStr = null;
        {
            String p2 = prog.replace(" ", "");
            int brace = p2.indexOf('{');
            if (brace == 0) condStr = null;
            else if (brace > 0) condStr = p2.substring(0, brace);
            else if (!p2.isEmpty()) condStr = p2;
            if (condStr != null && condStr.startsWith("BEGIN")) condStr = null;
        }
        StringBuilder b = new StringBuilder();
        long nr = 0;
        for (String[] d : data) {
            nr++;
            String line = d[1];
            String[] fl = splitFields(line, fs);
            if (condStr != null && !condOk(condStr, nr, fl, line)) continue;
            if (printExpr == null) b.append(line).append('\n');
            else {
                String e = printExpr;
                StringBuilder r = new StringBuilder();
                Matcher f = Pattern.compile("\\$(\\d+|NF|0)").matcher(e);
                int last = 0;
                while (f.find()) {
                    r.append(e, last, f.start());
                    String k = f.group(1);
                    String v;
                    if (k.equals("NF")) v = String.valueOf(fl.length);
                    else if (k.equals("0")) v = line;
                    else v = Integer.parseInt(k) <= fl.length ? fl[Integer.parseInt(k) - 1] : "";
                    r.append(v);
                    last = f.end();
                }
                r.append(e.substring(last));
                r.append('\n');
                c.w(r.toString().replace(",", ofs.equals(" ") ? "" : ofs));
            }
        }
        if (printExpr == null) c.w(b.toString());
        return 0;
    }

    static String[] splitFields(String line, String fs) {
        if (fs == null) return line.trim().split("\\s+");
        return line.split(Pattern.quote(fs), -1);
    }

    static double toNum(String s) {
        try { return Double.parseDouble(s.replaceAll("[^0-9.\\-]", "")); } catch (Exception e) { return 0; }
    }

    static boolean condOk(String cond, long nr, String[] fl, String line) {
        try {
            if (cond.startsWith("NR==")) return nr == Long.parseLong(cond.substring(4));
            if (cond.matches("NR>=\\d+&&NR<=\\d+")) {
                String[] p = cond.substring(4).split("&&NR<=");
                return nr >= Long.parseLong(p[0]) && nr <= Long.parseLong(p[1]);
            }
            if (cond.startsWith("length($0)>")) return line.length() > Integer.parseInt(cond.substring(11));
            Matcher m = Pattern.compile("^\\$(\\d+)(>=|<=|>|<)([\\d.]+)$").matcher(cond);
            if (m.matches()) {
                double v = Integer.parseInt(m.group(1)) <= fl.length ? toNum(fl[Integer.parseInt(m.group(1)) - 1]) : 0;
                double r = Double.parseDouble(m.group(3));
                switch (m.group(2)) {
                    case ">": return v > r;
                    case "<": return v < r;
                    case ">=": return v >= r;
                    default: return v <= r;
                }
            }
        } catch (Exception e) { return true; }
        return true;
    }

    /* ---------------- sort / uniq / cut / tr ---------------- */
    static int sortCmd(Ctx c, List<String> a) {
        boolean num = false, rev = false, uniq = false;
        int key = -1; String sep = null;
        String file = null;
        final int fKey0 = 0;
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.startsWith("-") && x.length() > 1) {
                for (char ch : x.substring(1).toCharArray()) {
                    if (ch == 'n') num = true; else if (ch == 'r') rev = true; else if (ch == 'u') uniq = true;
                }
                Matcher k = Pattern.compile("-k(\\d+)").matcher(x);
                if (k.find()) key = Integer.parseInt(k.group(1));
                Matcher t = Pattern.compile("-t(.)").matcher(x);
                if (t.find()) sep = t.group(1);
                continue;
            }
            file = x;
        }
        int[] rc = { 0 };
        List<String[]> data = loadLines(c, file, rc);
        if (rc[0] != 0) return rc[0];
        List<String> lines = new ArrayList<String>();
        for (String[] d : data) lines.add(d[1]);
        final int fKey = key;
        final String fSep = sep;
        final boolean fNum = num;
        Collections.sort(lines, (x, y) -> {
            if (fKey > 0) {
                String[] fx = splitFields(x, fSep), fy = splitFields(y, fSep);
                x = fKey <= fx.length ? fx[fKey - 1] : "";
                y = fKey <= fy.length ? fy[fKey - 1] : "";
            }
            if (fNum) {
                double dx = toNum(x), dy = toNum(y);
                return Double.compare(dx, dy);
            }
            return x.compareTo(y);
        });
        if (rev) Collections.reverse(lines);
        String prev = null;
        for (String l : lines) {
            if (uniq && l.equals(prev)) continue;
            prev = l;
            c.o(l);
        }
        return 0;
    }

    static int uniq(Ctx c, List<String> a) {
        boolean cnt = a.contains("-c"), dupOnly = a.contains("-d");
        String file = null;
        for (String x : a) if (!x.startsWith("-")) file = x;
        int[] rc = { 0 };
        List<String[]> data = loadLines(c, file, rc);
        if (rc[0] != 0) return rc[0];
        List<String> lines = new ArrayList<String>();
        for (String[] d : data) lines.add(d[1]);
        String prev = null;
        long n = 0;
        List<String> out = new ArrayList<String>();
        for (String l : lines) {
            if (l.equals(prev)) { n++; continue; }
            if (prev != null && (!dupOnly || n > 1)) out.add((cnt ? String.format("%7d ", n) : "") + prev);
            prev = l; n = 1;
        }
        if (prev != null && (!dupOnly || n > 1)) out.add((cnt ? String.format("%7d ", n) : "") + prev);
        for (String l : out) c.o(l);
        return 0;
    }

    static int cut(Ctx c, List<String> a) {
        String sep = null;
        String fields = null, chars = null;
        String file = null;
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            Matcher d = Pattern.compile("-d(.)").matcher(x);
            if (d.matches()) { sep = d.group(1); continue; }
            if (x.equals("-d") && i + 1 < a.size()) { sep = a.get(++i); continue; }
            Matcher f = Pattern.compile("-f([\\d,\\-]+)").matcher(x);
            if (f.matches()) { fields = f.group(1); continue; }
            if (x.equals("-f") && i + 1 < a.size()) { fields = a.get(++i); continue; }
            Matcher cc = Pattern.compile("-c([\\d,\\-]+)").matcher(x);
            if (cc.matches()) { chars = cc.group(1); continue; }
            if (x.equals("-c") && i + 1 < a.size()) { chars = a.get(++i); continue; }
            if (!x.startsWith("-")) file = x;
        }
        int[] rc = { 0 };
        List<String[]> data = loadLines(c, file, rc);
        if (rc[0] != 0) return rc[0];
        List<Integer> fl = parseRanges(fields);
        for (String[] d : data) {
            String line = d[1];
            if (chars != null) {
                StringBuilder b = new StringBuilder();
                for (int i : parseRanges(chars)) if (i <= line.length()) b.append(line.charAt(i - 1));
                c.o(b.toString());
            } else {
                String[] parts = splitFields(line, sep);
                StringBuilder b = new StringBuilder();
                boolean first = true;
                for (int i : fl) {
                    if (!first && sep != null) b.append(sep);
                    if (!first && sep == null) b.append(" ");
                    if (i <= parts.length) b.append(parts[i - 1]);
                    first = false;
                }
                c.o(b.toString());
            }
        }
        return 0;
    }

    static List<Integer> parseRanges(String spec) {
        List<Integer> out = new ArrayList<Integer>();
        if (spec == null) return out;
        for (String part : spec.split(",")) {
            if (part.contains("-")) {
                String[] p = part.split("-");
                for (int i = Integer.parseInt(p[0]); i <= Integer.parseInt(p[1]); i++) out.add(i);
            } else out.add(Integer.parseInt(part));
        }
        return out;
    }

    static int tr(Ctx c, List<String> a) {
        boolean del = a.contains("-d"), squeeze = a.contains("-s");
        List<String> rest = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) rest.add(x);
        String t = c.stdin;
        if (rest.isEmpty()) { c.e("用法: tr 'a-z' 'A-Z' < 文件"); return 2; }
        String set1 = expandSet(rest.get(0));
        String set2 = rest.size() > 1 ? expandSet(rest.get(1)) : "";
        StringBuilder b = new StringBuilder();
        if (del) {
            for (char ch : t.toCharArray()) if (set1.indexOf(ch) < 0) b.append(ch);
        } else {
            for (char ch : t.toCharArray()) {
                int i = set1.indexOf(ch);
                if (i >= 0) b.append(i < set2.length() ? set2.charAt(i) : (set2.isEmpty() ? ch : set2.charAt(set2.length() - 1)));
                else b.append(ch);
            }
        }
        String r = b.toString();
        if (squeeze) r = r.replaceAll("(.)\\1+", "$1");
        c.w(r.endsWith("\n") || r.isEmpty() ? r : r + "\n");
        return 0;
    }

    static String expandSet(String s) {
        if (s.equals("a-z")) return "abcdefghijklmnopqrstuvwxyz";
        if (s.equals("A-Z")) return "ABCDEFGHIJKLMNOPQRSTUVWXYZ";
        if (s.equals("0-9")) return "0123456789";
        return s.replace("\\r", "\r").replace("\\n", "\n").replace("\\t", "\t");
    }

    /* ---------------- paste / join / diff / comm ---------------- */
    static int paste(Ctx c, List<String> a) {
        List<String> files = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) files.add(x);
        List<List<String>> cols = new ArrayList<List<String>>();
        int[] rc = { 0 };
        for (String f : files) {
            List<String[]> d = loadLines(c, f, rc);
            List<String> col = new ArrayList<String>();
            for (String[] x : d) col.add(x[1]);
            cols.add(col);
        }
        int rows = 0;
        for (List<String> col : cols) rows = Math.max(rows, col.size());
        for (int i = 0; i < rows; i++) {
            StringBuilder b = new StringBuilder();
            for (int j = 0; j < cols.size(); j++) {
                if (j > 0) b.append('\t');
                b.append(i < cols.get(j).size() ? cols.get(j).get(i) : "");
            }
            c.o(b.toString());
        }
        return 0;
    }

    static int join(Ctx c, List<String> a) {
        List<String> files = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) files.add(x);
        if (files.size() < 2) { c.e("join: 需要两个文件"); return 2; }
        int[] rc = { 0 };
        List<String[]> d1 = loadLines(c, files.get(0), rc), d2 = loadLines(c, files.get(1), rc);
        java.util.Map<String, String> idx = new java.util.LinkedHashMap<String, String>();
        for (String[] r : d2) {
            String[] f = splitFields(r[1], null);
            if (f.length > 0) idx.put(f[0], r[1]);
        }
        for (String[] r : d1) {
            String[] f = splitFields(r[1], null);
            if (f.length > 0 && idx.containsKey(f[0])) {
                String[] rf = idx.get(f[0]).split("\s+", 2);
                c.o(r[1] + (rf.length > 1 ? " " + rf[1] : ""));
            }
        }
        return 0;
    }

    static int diff(Ctx c, List<String> a) {
        boolean unified = a.contains("-u"), rec = a.contains("-r");
        List<String> files = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) files.add(x);
        if (files.size() < 2) { c.e("diff: 缺少操作数"); return 2; }
        if (rec) { c.e("diff: 目录比较由逐文件比较代替"); }
        int[] rc = { 0 };
        List<String[]> d1 = loadLines(c, files.get(0), rc), d2 = loadLines(c, files.get(1), rc);
        List<String> l1 = new ArrayList<String>(), l2 = new ArrayList<String>();
        for (String[] x : d1) l1.add(x[1]);
        for (String[] x : d2) l2.add(x[1]);
        List<int[]> ops = diffOps(l1, l2);
        boolean changed = false;
        for (int[] op : ops) if (op[0] != 0) { changed = true; break; }
        if (!changed) return 0;
        if (unified) {
            c.o("--- " + files.get(0));
            c.o("+++ " + files.get(1));
            int i = 0;
            while (i < ops.size()) {
                int[] op = ops.get(i);
                c.o("@@ -" + (op[1] + 1) + " +" + (op[3] + 1) + " @@");
                while (i < ops.size() && ops.get(i)[0] == op[0]) {
                    int[] q = ops.get(i);
                    if (q[0] == -1) c.o("-" + l1.get(q[1]));
                    else if (q[0] == 1) c.o("+" + l2.get(q[3]));
                    else c.o(" " + l1.get(q[1]));
                    i++;
                }
            }
        } else {
            int i = 0;
            while (i < ops.size()) {
                int[] op = ops.get(i);
                int end = i;
                while (end + 1 < ops.size() && ops.get(end + 1)[0] == op[0]) end++;
                int[] last = ops.get(end);
                if (op[0] == 0) { i = end + 1; continue; }
                if (op[0] == -1 && ops.get(end)[0] == -1) c.o((op[1] + 1) + "d" + last[3]);
                else if (op[0] == 1) c.o((op[1] + 1) + "a" + last[3]);
                else c.o((op[1] + 1) + "c" + last[3]);
                while (i <= end) {
                    int[] q = ops.get(i);
                    if (q[0] == -1) c.o("< " + l1.get(q[1]));
                    else if (q[0] == 1) c.o("> " + l2.get(q[3]));
                    else c.o("---");
                    i++;
                }
            }
        }
        return 1;
    }

    /** 简单 LCS diff，返回 [d, i1, i2] 差异段：d=-1 删除 l1[i1]，d=1 新增 l2[i2]，d=0 相同 */
    static List<int[]> diffOps(List<String> l1, List<String> l2) {
        int n = l1.size(), m = l2.size();
        int[][] dp = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--)
            for (int j = m - 1; j >= 0; j--)
                dp[i][j] = l1.get(i).equals(l2.get(j)) ? dp[i + 1][j + 1] + 1 : Math.max(dp[i + 1][j], dp[i][j + 1]);
        List<int[]> ops = new ArrayList<int[]>();
        int i = 0, j = 0;
        while (i < n && j < m) {
            if (l1.get(i).equals(l2.get(j))) { ops.add(new int[]{ 0, i, -1, j }); i++; j++; }
            else if (dp[i + 1][j] >= dp[i][j + 1]) { ops.add(new int[]{ -1, i, -1, j + 1 }); i++; }
            else { ops.add(new int[]{ 1, i + 1, -1, j }); j++; }
        }
        while (i < n) { ops.add(new int[]{ -1, i, -1, j }); i++; }
        while (j < m) { ops.add(new int[]{ 1, i + 1, -1, j }); j++; }
        return ops;
    }

    static int comm(Ctx c, List<String> a) {
        List<String> files = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) files.add(x);
        if (files.size() < 2) { c.e("comm: 需要两个文件"); return 2; }
        int[] rc = { 0 };
        List<String> l1 = new ArrayList<String>(), l2 = new ArrayList<String>();
        for (String[] x : loadLines(c, files.get(0), rc)) l1.add(x[1]);
        for (String[] x : loadLines(c, files.get(1), rc)) l2.add(x[1]);
        java.util.TreeSet<String> s1 = new java.util.TreeSet<String>(l1), s2 = new java.util.TreeSet<String>(l2);
        for (String x : s1) if (!s2.contains(x)) c.o(x);
        for (String x : s2) if (!s1.contains(x)) c.o("\t" + x);
        for (String x : s1) if (s2.contains(x)) c.o("\t\t" + x);
        return 0;
    }

    /* ---------------- tee / xargs / 其他 ---------------- */
    static int tee(Ctx c, List<String> a) {
        boolean app = a.contains("-a");
        String file = null;
        for (String x : a) if (!x.startsWith("-")) file = x;
        c.w(c.stdin.endsWith("\n") ? c.stdin : c.stdin + "\n");
        if (file != null) {
            String abs = c.a(file);
            String err = app ? Core.append(c.s, abs, c.stdin.endsWith("\n") ? c.stdin : c.stdin + "\n")
                    : Core.write(c.s, abs, c.stdin);
            if (err != null) { c.e("tee: " + err); return 1; }
        }
        return 0;
    }

    static int xargs(Ctx c, List<String> a) {
        String cmd = String.join(" ", a).trim();
        String[] items = c.stdin.trim().split("\\s+");
        Engine eng = c.eng;
        if (cmd.isEmpty()) {
            c.o(c.stdin.trim());
            return 0;
        }
        int rc = 0;
        int per = -1;
        Matcher n = Pattern.compile("-n(\\d+)").matcher(cmd);
        if (n.find()) { per = Integer.parseInt(n.group(1)); cmd = cmd.replace(n.group(0), "").trim(); }
        if (per > 0) {
            for (int i = 0; i < items.length; i += per) {
                StringBuilder b = new StringBuilder();
                for (int k = i; k < Math.min(items.length, i + per); k++) b.append(items[k]).append(' ');
                rc = eng.runPipeline(c.s, cmd + " " + b.toString().trim(), c.out, c.err);
            }
        } else {
            StringBuilder b = new StringBuilder();
            for (String it : items) b.append(it).append(' ');
            rc = eng.runPipeline(c.s, cmd + " " + b.toString().trim(), c.out, c.err);
        }
        return rc;
    }

    static int strings(Ctx c, List<String> a) {
        String file = null;
        for (String x : a) if (!x.startsWith("-")) file = x;
        int[] rc = { 0 };
        String t = file == null ? c.stdin : Core.read(c.s, c.a(file), new StringBuilder());
        if (t == null) return 1;
        Matcher m = Pattern.compile("[\\x20-\\x7e]{4,}").matcher(t);
        while (m.find()) c.o(m.group());
        return 0;
    }

    static int od(Ctx c, List<String> a) {
        String file = null;
        for (String x : a) if (!x.startsWith("-")) file = x;
        int[] rc = { 0 };
        String t = file == null ? c.stdin : Core.read(c.s, c.a(file), new StringBuilder());
        if (t == null) return 1;
        byte[] bytes = t.getBytes();
        int off = 0;
        for (int i = 0; i < bytes.length; i += 16) {
            StringBuilder hex = new StringBuilder(), ch = new StringBuilder();
            for (int k = i; k < Math.min(bytes.length, i + 16); k++) {
                hex.append(String.format("%02x ", bytes[k]));
                ch.append(bytes[k] >= 32 && bytes[k] < 127 ? (char) bytes[k] : '.');
            }
            c.o(String.format("%08x  %-48s |%s|", off, hex.toString(), ch));
            off += 16;
        }
        c.o(String.format("%08x", off));
        return 0;
    }

    static int sumCmd(Ctx c, List<String> a) throws Exception {
        boolean sha = a.get(0).equals("sha256sum");
        String file = null;
        for (String x : a) if (!x.startsWith("-")) file = x;
        int[] rc = { 0 };
        String t = file == null ? c.stdin : Core.read(c.s, c.a(file), new StringBuilder());
        if (t == null) { c.e(file + ": 没有那个文件"); return 1; }
        java.security.MessageDigest md = java.security.MessageDigest.getInstance(sha ? "SHA-256" : "MD5");
        byte[] h = md.digest(t.getBytes());
        StringBuilder b = new StringBuilder();
        for (byte v : h) b.append(String.format("%02x", v));
        c.o(b + "  " + (file == null ? "-" : Core.homeRel(c.s, c.a(file))));
        return 0;
    }

    static int base64Cmd(Ctx c, List<String> a) {
        boolean dec = a.contains("-d");
        String file = null;
        for (String x : a) if (!x.startsWith("-")) file = x;
        String t = file == null ? c.stdin : Core.read(c.s, c.a(file), new StringBuilder());
        if (t == null) return 1;
        try {
            byte[] r = dec ? java.util.Base64.getDecoder().decode(t.trim()) : java.util.Base64.getEncoder().encode(t.getBytes());
            c.w(new String(r) + (dec ? "" : "\n"));
            return 0;
        } catch (Exception e) { c.e("base64: 无效输入"); return 1; }
    }

    static int rev(Ctx c, List<String> a) {
        String file = null;
        for (String x : a) if (!x.startsWith("-")) file = x;
        int[] rc = { 0 };
        List<String[]> d = loadLines(c, file, rc);
        for (String[] x : d) c.o(new StringBuilder(x[1]).reverse().toString());
        return 0;
    }
}
