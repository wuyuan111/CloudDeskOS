package servlet.dev;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import util.JsonUtil;

/**
 * 代码在线运行：POST /run_code  参数 lang(py|c|cpp|java), code
 * 借鉴 CodeJudge 的沙箱思路：
 *  - 危险关键字黑名单（文件/网络/进程/动态执行，按语言区分）
 *  - 编译 3 秒 / 运行 3 秒超时，超时强制终止
 *  - 输出截断（64KB）
 *  - 临时目录执行完即删
 */
@WebServlet(urlPatterns = {"/run_code", "/run_py"})
public class RunPyServlet extends HttpServlet {

    private static final String[] PY_BLACK = {
            "import os", "import subprocess", "import socket", "import shutil",
            "import ctypes", "subprocess", "os.system", "os.popen",
            "__import__", "eval(", "exec(", "open(", "breakpoint(", "pathlib"
    };
    private static final String[] CC_BLACK = {
            "system(", "fork(", "popen", "socket", "winsock", "windows.h",
            "exec", "__asm", "regedit", "cmd.exe"
    };
    private static final String[] JAVA_BLACK = {
            "Runtime", "ProcessBuilder", "System.exit", "java.io.File", "java.net",
            "Class.forName", "Unsafe"
    };

    private static final int MAX_OUTPUT = 64 * 1024;

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        Integer userId = (Integer) request.getSession().getAttribute("userId");
        if (userId == null) { response.setStatus(401); return; }

        String code = request.getParameter("code");
        String lang = request.getParameter("lang");
        boolean compileOnly = "compile".equals(request.getParameter("mode"));
        String stdinText = request.getParameter("stdin");
        if (stdinText == null) stdinText = "";
        if (lang == null || lang.isEmpty()) lang = "py";
        if (code == null || code.trim().isEmpty()) {
            response.getWriter().write(JsonUtil.obj("ok", false, "err", "代码为空"));
            return;
        }
        if (code.length() > 20000) {
            response.getWriter().write(JsonUtil.obj("ok", false, "err", "代码过长（上限 20000 字符）"));
            return;
        }
        String[] black = "java".equals(lang) ? JAVA_BLACK : ("c".equals(lang) || "cpp".equals(lang) ? CC_BLACK : PY_BLACK);
        String flat = code.replaceAll("\\s+", " ");
        for (String bad : black) {
            if (flat.contains(bad)) {
                response.getWriter().write(JsonUtil.obj("ok", false,
                        "err", "安全策略拦截：包含受限内容 [" + bad + "]"));
                return;
            }
        }

        File work = (File) getServletContext().getAttribute("javax.servlet.context.tempdir");
        if (work == null || !work.isDirectory()) {
            work = new File(System.getProperty("user.home"), ".clouddesk_tmp");
            if (!work.exists()) work.mkdirs();
        }
        File runDir = new File(work, "run_" + System.nanoTime());
        if (!runDir.mkdirs()) {
            response.getWriter().write(JsonUtil.obj("ok", false, "err", "无法创建临时目录"));
            return;
        }

        long start = System.currentTimeMillis();
        try {
            Process p;
            String out = "", err = "";
            boolean timeout = false;
            int exit = 0;

            if ("py".equals(lang)) {
                File f = new File(runDir, "main.py");
                writeFile(f, code);
                p = startFirst(runDir,
                        new String[]{"python", "-u", f.getAbsolutePath()},
                        new String[]{"py", "-u", f.getAbsolutePath()},
                        new String[]{"D:\\anacodna\\envs\\nlp_base\\python.exe", "-u", f.getAbsolutePath()},
                        new String[]{"python3", "-u", f.getAbsolutePath()});
                if (p == null) { fail(response, "未找到 Python 解释器"); return; }
                feedStdin(p, stdinText);
                Result r = waitWithOutput(p, 3000);
                out = r.out; err = r.err; timeout = r.timeout;
                if (!timeout) exit = p.exitValue();

            } else if ("c".equals(lang) || "cpp".equals(lang)) {
                boolean cpp = "cpp".equals(lang);
                File src = new File(runDir, cpp ? "main.cpp" : "main.c");
                writeFile(src, code);
                File exe = new File(runDir, "main.exe");
                String gccName = cpp ? "g++" : "gcc";
                Process cp = startFirst(runDir,
                        new String[]{gccName, "-O2", src.getAbsolutePath(), "-o", exe.getAbsolutePath()},
                        new String[]{"D:\\mingw64-new\\mingw64\\bin\\" + gccName + ".exe",
                                "-O2", src.getAbsolutePath(), "-o", exe.getAbsolutePath()});
                if (cp == null) { fail(response, "未找到 " + gccName + " 编译器"); return; }
                cp.getOutputStream().close();
                Result cr = waitWithOutput(cp, 3000);
                if (cr.timeout || cp.exitValue() != 0) {
                    response.getWriter().write(JsonUtil.obj("ok", true, "phase", "compile",
                            "timeout", cr.timeout, "code", cr.timeout ? -1 : cp.exitValue(), "ms", System.currentTimeMillis()-start,
                            "out", cr.out, "err", cr.err + (cr.timeout ? "\n[编译超时]" : "")));
                    return;
                }
                if (compileOnly) {
                    response.getWriter().write(JsonUtil.obj("ok", true, "phase", "compile", "compiled", true,
                            "timeout", false, "code", 0, "ms", System.currentTimeMillis() - start, "out", "", "err", ""));
                    return;
                }
                p = startFirst(runDir, new String[]{exe.getAbsolutePath()});
                if (p == null) { fail(response, "无法启动编译产物"); return; }
                feedStdin(p, stdinText);
                Result r = waitWithOutput(p, 3000);
                out = r.out; err = r.err; timeout = r.timeout;
                if (!timeout) exit = p.exitValue();

            } else {
                // Java：要求存在 public class Xxx，文件名与类名一致
                java.util.regex.Matcher m = java.util.regex.Pattern
                        .compile("public\\s+(?:final\\s+)?class\\s+(\\w+)").matcher(code);
                String cls = m.find() ? m.group(1) : "Main";
                File src = new File(runDir, cls + ".java");
                writeFile(src, code);
                Process cp = startFirst(runDir,
                        new String[]{"javac", "-encoding", "UTF-8", src.getAbsolutePath()},
                        new String[]{"D:\\java\\jdkk\\bin\\javac.exe", "-encoding", "UTF-8", src.getAbsolutePath()});
                if (cp == null) { fail(response, "未找到 javac 编译器"); return; }
                cp.getOutputStream().close();
                Result cr = waitWithOutput(cp, 3000);
                if (cr.timeout || cp.exitValue() != 0) {
                    response.getWriter().write(JsonUtil.obj("ok", true, "phase", "compile",
                            "timeout", cr.timeout, "code", cr.timeout ? -1 : cp.exitValue(), "ms", System.currentTimeMillis()-start,
                            "out", cr.out, "err", cr.err + (cr.timeout ? "\n[编译超时]" : "")));
                    return;
                }
                if (compileOnly) {
                    response.getWriter().write(JsonUtil.obj("ok", true, "phase", "compile", "compiled", true,
                            "cls", cls, "timeout", false, "code", 0, "ms", System.currentTimeMillis() - start, "out", "", "err", ""));
                    return;
                }
                p = startFirst(runDir,
                        new String[]{"java", "-Dfile.encoding=UTF-8", "-cp", runDir.getAbsolutePath(), cls},
                        new String[]{"D:\\java\\jdkk\\bin\\java.exe", "-Dfile.encoding=UTF-8", "-cp", runDir.getAbsolutePath(), cls});
                if (p == null) { fail(response, "无法启动 JVM"); return; }
                feedStdin(p, stdinText);
                Result r = waitWithOutput(p, 3000);
                out = r.out; err = r.err; timeout = r.timeout;
                if (!timeout) exit = p.exitValue();
            }

            String runPath = runDir.getAbsolutePath();
            out = out.replace(runPath, "代码");
            err = err.replace(runPath, "代码");
            response.getWriter().write(JsonUtil.obj(
                    "ok", true, "phase", "run",
                    "timeout", timeout,
                    "code", timeout ? -1 : exit,
                    "ms", System.currentTimeMillis() - start,
                    "out", out,
                    "err", err + (timeout ? "\n[超时] 运行超过 3 秒，已被强制终止" : "")
            ));
        } catch (Exception e) {
            response.getWriter().write(JsonUtil.obj("ok", false, "err", "运行器异常：" + e.getMessage()));
        } finally {
            deleteDir(runDir);
        }
    }

    private static class Result { String out = "", err = ""; boolean timeout = false; }

    private Process startFirst(File dir, String[]... candidates) {
        for (String[] cmd : candidates) {
            try {
                ProcessBuilder pb = new ProcessBuilder(cmd);
                pb.directory(dir);
                pb.environment().put("PYTHONIOENCODING", "utf-8");
                pb.environment().put("PYTHONUTF8", "1");
                return pb.start();
            } catch (IOException ignored) { }
        }
        return null;
    }

    private Result waitWithOutput(Process p, int timeoutMs) throws Exception {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        Thread t1 = pump(p.getInputStream(), outBuf);
        Thread t2 = pump(p.getErrorStream(), errBuf);
        boolean finished = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
        if (!finished) p.destroyForcibly();
        t1.join(500); t2.join(500);
        Result r = new Result();
        r.timeout = !finished;
        r.out = outBuf.toString("UTF-8");
        r.err = errBuf.toString("UTF-8");
        return r;
    }

    private Thread pump(InputStream in, ByteArrayOutputStream buf) {
        Thread t = new Thread(() -> {
            byte[] b = new byte[4096];
            int n;
            try {
                while ((n = in.read(b)) != -1) {
                    if (buf.size() < MAX_OUTPUT) buf.write(b, 0, Math.min(n, MAX_OUTPUT - buf.size()));
                }
            } catch (IOException ignored) { }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    private void feedStdin(Process p, String text) throws IOException {
        try {
            if (text != null && !text.isEmpty()) {
                if (!text.endsWith("\n")) text = text + "\n";
                p.getOutputStream().write(text.getBytes(StandardCharsets.UTF_8));
                p.getOutputStream().flush();
            }
        } finally {
            p.getOutputStream().close();
        }
    }

    private void writeFile(File f, String content) throws IOException {
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f), StandardCharsets.UTF_8)) {
            w.write(content);
        }
    }

    private void fail(HttpServletResponse response, String msg) throws IOException {
        response.getWriter().write(JsonUtil.obj("ok", false, "err", msg));
    }

    private void deleteDir(File dir) {
        File[] fs = dir.listFiles();
        if (fs != null) for (File f : fs) {
            if (f.isDirectory()) deleteDir(f); else f.delete();
        }
        dir.delete();
    }
}
