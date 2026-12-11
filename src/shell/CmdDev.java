package shell;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import shell.Engine.Ctx;
import java.util.Map;

/** 语言运行命令：gcc / javac / java / python / ./script（复用 run_session 真实运行器） */
public class CmdDev {

    public static volatile String BASE_URL = "http://127.0.0.1:8080/clouddesk";
    /** 进程内随机令牌：只用于本应用引擎调用 run_session，不对外暴露 */
    public static final String INTERNAL_TOKEN = java.util.UUID.randomUUID().toString();

    public static void init() {
        Engine.reg("gcc", CmdDev::cc, "gcc 文件.c [-o 名] 编译 C（生成可执行占位，用 ./名 运行）");
        Engine.reg("g++", CmdDev::cc, "g++ 文件.cpp [-o 名] 编译 C++");
        Engine.reg("javac", CmdDev::javac, "javac 文件.java 编译 Java");
        Engine.reg("java", CmdDev::javaRun, "java 类名 运行已编译的 Java 程序（真实运行）");
        Engine.reg("python", CmdDev::pyRun, "python 文件.py 运行 Python（真实运行）");
        Engine.reg("python3", CmdDev::pyRun, "同 python");
    }

    /* gcc / g++：生成真实存在的可执行占位文件 */
    static int cc(Ctx c, List<String> a) {
        String src = null, out = null;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-o") && i + 1 < a.size()) out = a.get(++i);
            else if (!a.get(i).startsWith("-")) src = a.get(i);
        }
        if (src == null) { c.e((a.contains("g++") ? "g++" : "gcc") + ": 未指定源文件"); return 1; }
        if (!src.endsWith(".c") && !src.endsWith(".cpp")) { c.e("gcc: 需要 .c/.cpp 源文件"); return 1; }
        String abs = c.a(src);
        if (Core.node(c.s, abs) == null) { c.e("gcc: " + src + ": 没有那个文件或目录"); return 1; }
        String outName = out != null ? out : "a.out";
        String err = Core.write(c.s, c.a(outName), "ELF:" + src);
        if (err != null) { c.e("gcc: " + err); return 1; }
        Core.setPerms(c.s, c.a(outName), "755");
        c.o("编译完成 → " + outName + "（用 ./" + outName + " 运行）");
        return 0;
    }

    static int javac(Ctx c, List<String> a) {
        if (a.isEmpty()) { c.e("用法: javac <文件>.java"); return 1; }
        String f = a.get(0);
        if (!f.endsWith(".java")) { c.e("javac: 需要 .java 源文件"); return 1; }
        String abs = c.a(f);
        if (Core.node(c.s, abs) == null) { c.e("javac: " + f + ": 没有那个文件或目录"); return 1; }
        String cls = Core.baseName(f).substring(0, Core.baseName(f).length() - 5);
        String err = Core.write(c.s, c.a(cls + ".class"), "CLASS:" + cls + ":" + f);
        if (err != null) { c.e("javac: " + err); return 1; }
        c.o("编译完成 → " + cls + ".class（用 java " + cls + " 运行）");
        return 0;
    }

    /* java 类名 / python 文件.py / ./a.out：调用 run_session 真实运行 */
    static int javaRun(Ctx c, List<String> a) throws Exception {
        if (a.isEmpty()) { c.e("用法: java <类名>"); return 1; }
        String cls = a.get(0).replace(".class", "");
        String clsPath = c.a(cls + ".class");
        Map<String, Object> n = Core.node(c.s, clsPath);
        if (n == null) { c.e("Error: 找不到或无法加载主类 " + cls + "（请先用 javac 编译）"); return 1; }
        String marker = String.valueOf(n.get("content"));
        String srcName = marker.startsWith("CLASS:") ? marker.substring(6).split(":", 2)[1] : cls + ".java";
        String src = Core.read(c.s, c.a(srcName), new StringBuilder());
        if (src == null) { c.e("java: 找不到源文件 " + srcName); return 1; }
        return runViaSession(c, "java", src);
    }

    static int pyRun(Ctx c, List<String> a) throws Exception {
        if (a.isEmpty()) { c.e("用法: python3 <文件>.py"); return 1; }
        String f = a.get(0);
        String src = Core.read(c.s, c.a(f), new StringBuilder());
        if (src == null) { c.e("python3: can't open file '" + f + "': 没有那个文件或目录"); return 2; }
        return runViaSession(c, "py", src);
    }

    /** 运行 ./脚本：.py 走 Python，.sh 走内置脚本引擎 */
    public static int execFile(Ctx c, String fileArg, List<String> rest) throws Exception {
        String abs = c.a(fileArg);
        Map<String, Object> n = Core.node(c.s, abs);
        if (n == null) { c.e("bash: " + fileArg + ": 没有那个文件或目录"); return 127; }
        String perm = String.valueOf(n.get("perms"));
        if (perm.length() == 3 && (Character.getNumericValue(perm.charAt(2)) & 1) == 0) {
            c.e("bash: " + fileArg + ": 权限不够（先 chmod +x " + fileArg + "）");
            return 126;
        }
        String content = Core.read(c.s, abs, new StringBuilder());
        if (content == null) { c.e(fileArg + ": 二进制文件"); return 126; }
        if (fileArg.endsWith(".py") || (content.startsWith("#!") && content.contains("python"))) {
            return runViaSession(c, "py", content.replaceFirst("#!.*\n", ""));
        }
        if (fileArg.endsWith(".class") || marker(content, "CLASS:")) {
            String srcName = content.substring(6).split(":", 2)[1];
            String src = Core.read(c.s, c.a(srcName), new StringBuilder());
            return src == null ? 1 : runViaSession(c, "java", src);
        }
        if (content.startsWith("ELF:") || marker(content, "ELF:")) {
            String srcName = content.substring(4);
            String src = Core.read(c.s, c.a(srcName), new StringBuilder());
            if (src == null) { c.e(fileArg + ": 无法找到源 " + srcName); return 1; }
            return runViaSession(c, srcName.endsWith(".cpp") ? "cpp" : "c", src);
        }
        return c.eng.runScript(c.s, content, c.out, c.err);
    }

    static boolean marker(String s, String prefix) { return s != null && s.startsWith(prefix); }

    /** 调用 run_session 真实运行代码，输出回终端 */
    static int runViaSession(Ctx c, String lang, String code) throws Exception {
        String base = BASE_URL;
        String body = "action=start&lang=" + lang + "&code=" + java.net.URLEncoder.encode(code, "UTF-8");
        String resp = httpPost(base + "/run_session", body);
        String id = jsonStr(resp, "id");
        /* start 失败时只回了 {"ok":false,"err":"..."}，别再把这个 JSON 原样丢给用户看 */
        if (id == null) {
            String err = jsonStr(resp, "err");
            c.e("运行失败: " + (err == null ? resp : err) + "\n");
            return 1;
        }
        long deadline = System.currentTimeMillis() + 35000;
        StringBuilder last = new StringBuilder();
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(400);
            String pr = httpGet(base + "/run_session?action=poll&id=" + id);
            Boolean done = jsonBool(pr, "done");
            String out = jsonStr(pr, "out");
            if (out != null && out.length() > last.length()) {
                c.w(out.substring(last.length()));
                last.setLength(0);
                last.append(out);
            }
            if (done != null && done) {
                Integer rc = jsonInt(pr, "code");
                return rc == null ? 0 : rc;
            }
        }
        httpGet(base + "/run_session?action=kill&id=" + id);
        c.w("\n（超时，进程已终止）\n");
        return 124;
    }

    static String httpPost(String url, String body) throws Exception {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        conn.setRequestMethod("POST");
        conn.setRequestProperty("X-CloudDesk-Internal", INTERNAL_TOKEN);
        conn.setDoOutput(true);
        conn.setConnectTimeout(5000);
        conn.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
        return read(conn);
    }

    static String httpGet(String url) throws Exception {
        java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        conn.setConnectTimeout(5000); conn.setReadTimeout(5000);
        conn.setRequestProperty("X-CloudDesk-Internal", INTERNAL_TOKEN);
        return read(conn);
    }

    static String read(java.net.HttpURLConnection conn) throws Exception {
        java.io.InputStream in = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        if (in != null) { byte[] b = new byte[8192]; int n; while ((n = in.read(b)) > 0) bo.write(b, 0, n); }
        return bo.toString("UTF-8");
    }

    /* 极简 JSON 字段提取 */
    static String jsonStr(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        if (!m.find()) {
            java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(-?\\d+)").matcher(json);
            return m2.find() ? m2.group(1) : null;
        }
        return m.group(1).replace("\\n", "\n").replace("\\r", "").replace("\\t", "\t").replace("\\\"", "\"");
    }

    static Integer jsonInt(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(-?\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : null;
    }

    static Boolean jsonBool(String json, String key) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*(true|false)").matcher(json);
        return m.find() ? Boolean.parseBoolean(m.group(1)) : null;
    }
}
