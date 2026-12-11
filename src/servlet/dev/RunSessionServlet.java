package servlet.dev;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import shell.Core;
import util.JsonUtil;

/**
 * 交互式运行会话：/run_session
 *  action=start  lang,code          → 编译并启动，返回 id（stdout/stderr 持续缓存）
 *  action=poll   id                 → 返回 {done, code, out(全量)}
 *  action=input  id,text            → 把一行文本写入进程 stdin
 *  action=kill   id                 → 强制结束
 * 安全：按语言黑名单、编译 3 秒超时、总时长 60 秒强制回收、输出 256KB 截断。
 */
@WebServlet("/run_session")
public class RunSessionServlet extends HttpServlet {

    private static final Map<String, Sess> SESS = new ConcurrentHashMap<String, Sess>();
    private static final int MAX_OUTPUT = 256 * 1024;

    /* Python 黑名单：覆盖直接调用 + 反射绕过链（getattr/__builtins__/__class__ 等） */
    private static final String[] PY_BLACK = {
            "import os", "import subprocess", "import socket", "import shutil",
            "import ctypes", "import pty", "import pathlib", "from os",
            "subprocess", "os.system", "os.popen", "os.fork", "os.exec", "os.spawn",
            "os.remove", "os.rmdir", "os.unlink", "os.rename", "shutil.",
            "__import__", "eval(", "exec(", "compile(", "open(", "breakpoint(",
            "getattr", "setattr", "delattr", "globals(", "locals(", "vars(",
            "__builtins__", "__class__", "__mro__", "__base__", "__bases__",
            "__subclasses__", "__globals__", "__code__", "__dict__", "__closure__",
            "func_globals", "importlib", "ctypes", "pty.", "pickle", "marshal"
    };
    private static final String[] CC_BLACK = {
            "system(", "fork(", "popen", "socket", "winsock", "windows.h",
            "exec", "__asm", "regedit"
    };
    private static final String[] JAVA_BLACK = {
            "Runtime", "ProcessBuilder", "System.exit", "java.io.File", "java.net",
            "Class.forName", "Unsafe"
    };

    static class Sess {
        int ownerId = -1;          /* 创建该会话的用户（内部引擎为 0） */
        Process p;
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        volatile boolean done = false;
        volatile int code = -1;
        long born = System.currentTimeMillis();
        File dir;
        String lang;
    }

    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        handle(req, resp);
    }

    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        handle(req, resp);
    }

    private void handle(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        req.setCharacterEncoding("UTF-8");
        resp.setContentType("application/json;charset=UTF-8");
        Integer userId = (Integer) req.getSession().getAttribute("userId");
        if (userId == null) {
            String tok = req.getHeader("X-CloudDesk-Internal");
            boolean internal = tok != null && tok.equals(shell.CmdDev.INTERNAL_TOKEN);
            if (internal) userId = 0;                      /* 仅本进程引擎内部调用 */
            else { resp.setStatus(401); return; }
        }
        sweep();

        String action = req.getParameter("action");
        try {
            if ("start".equals(action)) {
                start(req, resp, userId);
            } else if ("poll".equals(action)) {
                Sess s = owned(req, resp, userId, "poll");
                if (s == null) return;
                String out;
                synchronized (s.buf) {
                    out = new String(s.buf.toByteArray(), "UTF-8");
                }
                if (s.done) SESS.remove(req.getParameter("id"));
                resp.getWriter().write(JsonUtil.obj("ok", true, "done", s.done,
                        "code", s.code, "out", out));
            } else if ("input".equals(action)) {
                Sess s = owned(req, resp, userId, "input");
                if (s == null) return;
                if (s.done) { resp.getWriter().write(JsonUtil.obj("ok", false, "err", "进程已结束")); return; }
                String text = req.getParameter("text");
                if (text == null) text = "";
                byte[] bytes = "c".equals(s.lang) || "cpp".equals(s.lang)
                        ? (text + "\r\n").getBytes("GBK")
                        : (text + "\n").getBytes(StandardCharsets.UTF_8);
                try {
                    s.p.getOutputStream().write(bytes);
                    s.p.getOutputStream().flush();
                    resp.getWriter().write(JsonUtil.obj("ok", true));
                } catch (IOException e) {
                    resp.getWriter().write(JsonUtil.obj("ok", false, "err", "写入失败：" + e.getMessage()));
                }
            } else if ("kill".equals(action)) {
                Sess s = owned(req, resp, userId, "kill");
                if (s == null) return;
                try { s.p.destroyForcibly(); } catch (Exception ignored) { }
                resp.getWriter().write(JsonUtil.obj("ok", true));
            } else {
                resp.getWriter().write(JsonUtil.obj("ok", false, "err", "未知操作"));
            }
        } catch (Exception e) {
            resp.getWriter().write(JsonUtil.obj("ok", false, "err", "运行器异常：" + e.getMessage()));
        }
    }

    /** 取会话并校验归属：只有创建者（或内部引擎 userId=0）可操作 */
    private static Sess owned(HttpServletRequest req, HttpServletResponse resp, int userId, String action)
            throws IOException {
        Sess s = SESS.get(req.getParameter("id"));
        if (s == null) {
            resp.getWriter().write(JsonUtil.obj("ok", false, "err", "会话不存在"));
            return null;
        }
        if (s.ownerId != 0 && s.ownerId != userId) {
            resp.getWriter().write(JsonUtil.obj("ok", false, "err", "无权操作该会话"));
            Core.log("auth", "run_session", "拒绝跨用户 " + action + "：target=" + s.ownerId + " by=" + userId);
            return null;
        }
        return s;
    }

    private static boolean isLocal(HttpServletRequest req) {
        String addr = req.getRemoteAddr();
        return "127.0.0.1".equals(addr) || "0:0:0:0:0:0:0:1".equals(addr) || "localhost".equals(addr);
    }

    private void start(HttpServletRequest req, HttpServletResponse resp, int ownerId) throws Exception {
        String code = req.getParameter("code");
        String lang = req.getParameter("lang");
        if (lang == null || lang.isEmpty()) lang = "py";
        if (code == null || code.trim().isEmpty()) {
            resp.getWriter().write(JsonUtil.obj("ok", false, "err", "代码为空")); return;
        }
        if (code.length() > 20000) {
            resp.getWriter().write(JsonUtil.obj("ok", false, "err", "代码过长（上限 20000 字符）")); return;
        }
        String[] black = "java".equals(lang) ? JAVA_BLACK
                : ("c".equals(lang) || "cpp".equals(lang) ? CC_BLACK : PY_BLACK);
        String flat = code.replaceAll("\\s+", " ");
        /* 去引号/反斜杠后再匹配一次，防止 "ev"+"al" 这类拼接绕过 */
        String unquoted = code.replaceAll("[\"'\\\\`]", "").replaceAll("\\s+", "");
        for (String bad : black) {
            String need = bad.replaceAll("[\"'\\\\`]", "").replaceAll("\\s+", "");
            if (flat.contains(bad) || (need.length() >= 4 && unquoted.contains(need))) {
                resp.getWriter().write(JsonUtil.obj("ok", false,
                        "err", "安全策略拦截：包含受限内容 [" + bad + "]")); return;
            }
        }
        /* Python 追加：任何属性逃逸链一律拒绝。
           黑名单挡不住 sys.stdout._wrap_close 这类"合法属性名 + 危险对象"的组合，
           只能从结构上禁掉：双下划线属性访问、builtins 直取、异常对象反射。 */
        if ("py".equals(lang)) {
            String low = code.replaceAll("\\s+", "").replaceAll("\\s", "");
            String[] danger = {
                    "__class__", "__base__", "__bases__", "__mro__", "__subclasses__",
                    "__globals__", "__code__", "__dict__", "__closure__", "__self__",
                    "__builtins__", "_wrap_close", "builtins", "getattr", "setattr",
                    "delattr", "vars(", "globals(", "locals(", "compile(", "__import__",
                    "importlib", "func_globals", "func_code", "im_", "gi_", "cr_", "ag_"
            };
            for (String bad : danger) {
                if (low.contains(bad)) {
                    resp.getWriter().write(JsonUtil.obj("ok", false,
                            "err", "安全策略拦截：包含受限内容 [" + bad + "]")); return;
                }
            }
            /* 任何形式的属性链逃逸：X.y 形式的连续下划线访问 */
            if (low.matches(".*\\.__[a-z_]+.*")) {
                resp.getWriter().write(JsonUtil.obj("ok", false,
                        "err", "安全策略拦截：疑似反射绕过")); return;
            }
        }

        File work = (File) getServletContext().getAttribute("javax.servlet.context.tempdir");
        if (work == null || !work.isDirectory()) {
            work = new File(System.getProperty("user.home"), ".clouddesk_tmp");
            if (!work.exists()) work.mkdirs();
        }
        File dir = new File(work, "sess_" + System.nanoTime());
        dir.mkdirs();

        Process p = null;
        if ("py".equals(lang)) {
            File f = new File(dir, "main.py");
            writeFile(f, code);
            p = startFirst(dir,
                    new String[]{"python", "-u", f.getAbsolutePath()},
                    new String[]{"py", "-u", f.getAbsolutePath()},
                    new String[]{"D:\\anacodna\\envs\\nlp_base\\python.exe", "-u", f.getAbsolutePath()},
                    new String[]{"python3", "-u", f.getAbsolutePath()});
        } else if ("c".equals(lang) || "cpp".equals(lang)) {
            boolean cpp = "cpp".equals(lang);
            File src = new File(dir, cpp ? "main.cpp" : "main.c");
            writeFile(src, code);
            File exe = new File(dir, "main.exe");
            String gcc = cpp ? "g++" : "gcc";
            Process cp = startFirst(dir,
                    new String[]{gcc, "-O2", src.getAbsolutePath(), "-o", exe.getAbsolutePath()},
                    new String[]{"D:\\mingw64-new\\mingw64\\bin\\" + gcc + ".exe",
                            "-O2", src.getAbsolutePath(), "-o", exe.getAbsolutePath()});
            if (cp == null) { fail(resp, dir, "未找到 " + gcc + " 编译器"); return; }
            String cerr = compileWait(cp);
            if (cerr != null) { fail(resp, dir, "编译失败：\n" + cerr); return; }
            p = startFirst(dir, new String[]{exe.getAbsolutePath()});
        } else {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("public\\s+(?:final\\s+)?class\\s+(\\w+)").matcher(code);
            String cls = m.find() ? m.group(1) : "Main";
            File src = new File(dir, cls + ".java");
            writeFile(src, code);
            Process cp = startFirst(dir,
                    new String[]{"javac", "-encoding", "UTF-8", src.getAbsolutePath()},
                    new String[]{"D:\\java\\jdkk\\bin\\javac.exe", "-encoding", "UTF-8", src.getAbsolutePath()});
            if (cp == null) { fail(resp, dir, "未找到 javac 编译器"); return; }
            String cerr = compileWait(cp);
            if (cerr != null) { fail(resp, dir, "编译失败：\n" + cerr); return; }
            p = startFirst(dir,
                    new String[]{"java", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8",
                            "-cp", dir.getAbsolutePath(), cls},
                    new String[]{"D:\\java\\jdkk\\bin\\java.exe", "-Dfile.encoding=UTF-8",
                            "-Dstdout.encoding=UTF-8", "-cp", dir.getAbsolutePath(), cls});
        }
        if (p == null) { fail(resp, dir, "无法启动进程"); return; }

        final Process fp = p;
        final Sess s = new Sess();
        s.ownerId = ownerId;
        s.p = fp; s.dir = dir; s.lang = lang;
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        SESS.put(id, s);

        pump(p.getInputStream(), s);
        pump(p.getErrorStream(), s);
        Thread waiter = new Thread(() -> {
            try {
                fp.waitFor(60, TimeUnit.SECONDS);
                if (fp.isAlive()) fp.destroyForcibly();
                s.code = fp.isAlive() ? 124 : fp.exitValue();
            } catch (Exception ignored) { }
            s.done = true;
        });
        waiter.setDaemon(true);
        waiter.start();

        resp.getWriter().write(JsonUtil.obj("ok", true, "id", id));
    }

    private String compileWait(Process cp) throws Exception {
        cp.getOutputStream().close();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Thread t1 = new Thread(() -> drain(cp.getInputStream(), out));
        Thread t2 = new Thread(() -> drain(cp.getErrorStream(), err));
        t1.setDaemon(true); t2.setDaemon(true); t1.start(); t2.start();
        /* 3 秒太紧：mingw 首次编译 + 杀软扫描新生成的 exe 很容易顶到 3s，
           负载稍高就必然误报"编译超时"，放宽到 15 秒 */
        boolean ok = cp.waitFor(15, TimeUnit.SECONDS);
        if (!ok) { cp.destroyForcibly(); return "编译超时（超过 15 秒）"; }
        t1.join(500); t2.join(500);
        if (cp.exitValue() != 0) {
            String e = err.toString("UTF-8");
            return e.isEmpty() ? out.toString("UTF-8") : e;
        }
        return null;
    }

    private void fail(HttpServletResponse resp, File dir, String msg) throws IOException {
        deleteDir(dir);
        resp.getWriter().write(JsonUtil.obj("ok", false, "err", msg));
    }

    private void pump(InputStream in, Sess s) {
        Thread t = new Thread(() -> {
            byte[] b = new byte[4096];
            int n;
            try {
                while ((n = in.read(b)) != -1) {
                    synchronized (s.buf) {
                        if (s.buf.size() < MAX_OUTPUT) s.buf.write(b, 0, Math.min(n, MAX_OUTPUT - s.buf.size()));
                    }
                }
            } catch (IOException ignored) { }
        });
        t.setDaemon(true);
        t.start();
    }

    private void drain(InputStream in, ByteArrayOutputStream out) {
        try {
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) != -1) out.write(b, 0, n);
        } catch (IOException ignored) { }
    }

    private Process startFirst(File dir, String[]... candidates) {
        for (String[] cmd : candidates) {
            try {
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(dir);
                pb.environment().put("PYTHONIOENCODING", "utf-8");
                pb.environment().put("PYTHONUTF8", "1");
                /* 别把宿主 JVM 的 JDK_JAVA_OPTIONS / JAVA_TOOL_OPTIONS 传下去，
                   否则每次 java 运行都会先打一行 "Picked up JDK_JAVA_OPTIONS: ..." */
                pb.environment().remove("JDK_JAVA_OPTIONS");
                pb.environment().remove("JAVA_TOOL_OPTIONS");
                pb.environment().remove("_JAVA_OPTIONS");
                pb.redirectErrorStream(false);
                return pb.start();
            } catch (IOException ignored) { }
        }
        return null;
    }

    private void sweep() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Sess>> it = SESS.entrySet().iterator();
        while (it.hasNext()) {
            Sess s = it.next().getValue();
            if (now - s.born > 120000) {
                try { if (s.p.isAlive()) s.p.destroyForcibly(); } catch (Exception ignored) { }
                deleteDir(s.dir);
                it.remove();
            }
        }
    }

    private void writeFile(File f, String content) throws IOException {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(content);
        }
    }

    private void deleteDir(File dir) {
        if (dir == null) return;
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) {
            if (f.isDirectory()) deleteDir(f); else f.delete();
        }
        dir.delete();
    }
}
