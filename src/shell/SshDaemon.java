package shell;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.util.List;
import java.util.Map;

import org.apache.sshd.server.SshServer;
import org.apache.sshd.server.channel.ChannelSession;
import org.apache.sshd.server.command.Command;
import org.apache.sshd.server.command.CommandFactory;
import org.apache.sshd.server.keyprovider.SimpleGeneratorHostKeyProvider;
import org.apache.sshd.server.Environment;
import org.apache.sshd.server.session.ServerSession;

import dao.BaseDao;
import util.MD5Util;

/** 真实 SSH 服务（Apache MINA SSHD），端口 2222，与网页终端共用同一命令引擎与文件系统 */
public class SshDaemon {

    public static final int PORT = resolvePort();

    private static int resolvePort() {
        String v = System.getProperty("clouddesk.sshPort");
        if (v == null) v = System.getenv("CLOUDDESK_SSH_PORT");
        try { return v == null ? 2222 : Integer.parseInt(v.trim()); } catch (Exception e) { return 2222; }
    }
    private static volatile SshServer server;

    public static synchronized boolean isRunning() { return server != null; }

    public static synchronized void start() {
        if (server != null) return;
        try {
            Core.initSystemTree();
            SshServer s = SshServer.setUpDefaultServer();
            s.setPort(PORT);
            /* 主机密钥固定在“用户主目录/.cloudos/”下：与 IDEA 启动/手动 catalina 启动、
               临时目录清理都无关，客户端不会再报 HOST IDENTIFICATION HAS CHANGED */
            java.nio.file.Path keyDir = java.nio.file.Paths.get(System.getProperty("user.home"), ".cloudos");
            try { java.nio.file.Files.createDirectories(keyDir); } catch (Exception ignore) { }
            java.nio.file.Path keyPath = keyDir.resolve("cloudos_hostkey.ser");
            SimpleGeneratorHostKeyProvider kp = new SimpleGeneratorHostKeyProvider(keyPath);
            kp.setAlgorithm("RSA");
            kp.setKeySize(2048);
            s.setKeyPairProvider(kp);
            s.setPasswordAuthenticator(SshDaemon::auth);
            s.setShellFactory(channel -> new ShellCommand());
            s.setCommandFactory(new CommandFactory() {
                @Override
                public Command createCommand(ChannelSession channel, String command) {
                    return new ExecCommand(command);
                }
            });
            s.start();
            server = s;
            Core.log("systemd", "sshd", "sshd 已启动，监听端口 " + PORT);
        } catch (Exception e) {
            Core.log("systemd", "sshd", "sshd 启动失败: " + e.getMessage());
            server = null;
        }
    }

    public static synchronized void stop() {
        if (server == null) return;
        try { server.stop(true); } catch (IOException ignored) { }
        server = null;
        Core.log("systemd", "sshd", "sshd 已停止");
    }

    private static boolean auth(String username, String password, ServerSession session) {
        if (username == null || password == null) return false;
        List<Map<String, Object>> r = Core.dao.select("SELECT id,password FROM user WHERE username=?",
                new Object[]{ username });
        if (r.isEmpty()) return false;
        String stored = String.valueOf(r.get(0).get("password"));
        String calc = MD5Util.encode(password);
        String ip = "127.0.0.1";
        try {
            Object ra = session.getIoSession().getRemoteAddress();
            if (ra != null) ip = String.valueOf(ra).replaceFirst("^/|:\\d+$", "");
        } catch (Exception ignore) { }
        boolean ok = stored.equals(calc);
        if (ok) {
            int uid = ((Number) r.get(0).get("id")).intValue();
            Core.initSystemTree();
            Core.dao.update("INSERT INTO syslog (user_id,facility,unit,msg) VALUES (?,?,?,?)",
                    new Object[]{ uid, "auth", "sshd", "接受来自 " + ip + " 的密码登录：用户 " + username });
        } else {
            Core.dao.update("INSERT INTO syslog (user_id,facility,unit,msg) VALUES (NULL,'auth','sshd',?)",
                    new Object[]{ "来自 " + ip + " 的密码登录失败：用户 " + username + "（暴力破解排查可查本日志）" });
        }
        return ok;
    }

    /* ================= 交互式 shell ================= */
    static class ShellCommand implements Command {
        private InputStream in;
        private OutputStream out, err;
        private org.apache.sshd.server.ExitCallback cb;
        private Thread thread;

        @Override
        public void setInputStream(InputStream in) { this.in = in; }
        @Override
        public void setOutputStream(OutputStream out) { this.out = out; }
        @Override
        public void setErrorStream(OutputStream err) { this.err = err; }
        @Override
        public void setExitCallback(org.apache.sshd.server.ExitCallback cb) { this.cb = cb; }

        @Override
        public void start(ChannelSession channel, Environment env) throws IOException {
            String user = channel.getSession().getUsername();
            int uid = CmdBasic.uidOf(user);
            Engine eng = new Engine();
            Core.Session s = newSession(user, uid);
            print(out, "CloudOS " + Core.kv("hostname", "cloudos") + " (web-kernel 2.0)\r\n");
            print(out, "真实 SSH 会话：命令与网页终端共用同一引擎，操作同一份文件系统。\r\n");
            print(out, "输入 help 查看命令；←/→ Home/End Delete 可改命令；exit 退出。\r\n\r\n");
            thread = new Thread(() -> {
                final String CRLF = "\r\n";
                final String CR = "\r";
                final String ESC2K = "\u001b[2K";
                java.io.ByteArrayOutputStream lineBuf = new java.io.ByteArrayOutputStream();
                final int[] cur = { 0 };
                final String[] hd = { null, null };
                final String[] hdExtra = { null };   /* "1" = >> 追加模式 */
                final StringBuilder hdBuf = new StringBuilder();
                final StringBuilder esc = new StringBuilder();
                final boolean[] inEsc = { false };
                final int[] histIdx = { -1 };
                final String[] histDraft = { "" };

                Runnable redraw = () -> {
                    try {
                        String line = new String(lineBuf.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                        print(out, CR + ESC2K + promptString(s, hd[0] != null ? "> " : null) + line);
                        byte[] all = lineBuf.toByteArray();
                        int rest = all.length - cur[0];
                        if (rest > 0) {
                            String suffix = new String(java.util.Arrays.copyOfRange(all, cur[0], all.length),
                                    java.nio.charset.StandardCharsets.UTF_8);
                            int w = 0;
                            for (int k = 0; k < suffix.length(); ) {
                                int cp = suffix.codePointAt(k);
                                w += (cp >= 0x1100 && cp <= 0xFFFF && !(cp >= 0x2000 && cp <= 0x206F)) ? 2 : 1;
                                k += Character.charCount(cp);
                            }
                            if (w > 0) print(out, "\u001b[" + w + "D");
                        }
                    } catch (Exception ignore) { }
                };
                Runnable moveLeft = () -> {
                    if (cur[0] <= 0) return;
                    byte[] all = lineBuf.toByteArray();
                    int k = cur[0] - 1;
                    while (k > 0 && (all[k] & 0xC0) == 0x80) k--;
                    cur[0] = k;
                    redraw.run();
                };
                Runnable moveRight = () -> {
                    byte[] all = lineBuf.toByteArray();
                    if (cur[0] >= all.length) return;
                    int k = cur[0] + 1;
                    while (k < all.length && (all[k] & 0xC0) == 0x80) k++;
                    cur[0] = k;
                    redraw.run();
                };
                Runnable delBefore = () -> {
                    if (cur[0] <= 0) return;
                    byte[] all = lineBuf.toByteArray();
                    int st = cur[0] - 1;
                    while (st > 0 && (all[st] & 0xC0) == 0x80) st--;
                    byte[] nb = new byte[all.length - (cur[0] - st)];
                    System.arraycopy(all, 0, nb, 0, st);
                    System.arraycopy(all, cur[0], nb, st, all.length - cur[0]);
                    lineBuf.reset();
                    try { lineBuf.write(nb); } catch (Exception ignore) { }
                    cur[0] = st;
                    redraw.run();
                };
                Runnable delAt = () -> {
                    byte[] all = lineBuf.toByteArray();
                    if (cur[0] >= all.length) return;
                    int en = cur[0] + 1;
                    while (en < all.length && (all[en] & 0xC0) == 0x80) en++;
                    byte[] nb = new byte[all.length - (en - cur[0])];
                    System.arraycopy(all, 0, nb, 0, cur[0]);
                    System.arraycopy(all, en, nb, cur[0], all.length - en);
                    lineBuf.reset();
                    try { lineBuf.write(nb); } catch (Exception ignore) { }
                    redraw.run();
                };
                Runnable clearAll = () -> { lineBuf.reset(); cur[0] = 0; };

                try {
                    prompt(out, s);
                    byte[] b = new byte[1024];
                    while (true) {
                        int n = in.read(b);
                        if (n < 0) break;
                        for (int i = 0; i < n; i++) {
                            int c = b[i] & 0xff;

                            if (inEsc[0]) {
                                esc.append((char) c);
                                char last = (char) c;
                                if ((last >= 'A' && last <= 'Z') || last == '~') {
                                    inEsc[0] = false;
                                    String seq = esc.toString();
                                    esc.setLength(0);
                                    boolean typing = hd[0] == null && s.pendingAuth == null;
                                    if (typing && seq.endsWith("A")) {
                                        if (!s.history.isEmpty()) {
                                            if (histIdx[0] == -1) {
                                                histDraft[0] = new String(lineBuf.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                                                histIdx[0] = s.history.size() - 1;
                                            } else if (histIdx[0] > 0) histIdx[0]--;
                                            clearAll.run();
                                            try { lineBuf.write(s.history.get(histIdx[0]).getBytes("UTF-8")); } catch (Exception ignore) { }
                                            cur[0] = lineBuf.size();
                                            redraw.run();
                                        }
                                    } else if (typing && seq.endsWith("B")) {
                                        if (histIdx[0] != -1) {
                                            histIdx[0]++;
                                            String v2 = histIdx[0] >= s.history.size() ? histDraft[0] : s.history.get(histIdx[0]);
                                            if (histIdx[0] >= s.history.size()) histIdx[0] = -1;
                                            clearAll.run();
                                            try { lineBuf.write(v2.getBytes("UTF-8")); } catch (Exception ignore) { }
                                            cur[0] = lineBuf.size();
                                            redraw.run();
                                        }
                                    } else if (seq.endsWith("D")) {
                                        moveLeft.run();
                                    } else if (seq.endsWith("C")) {
                                        moveRight.run();
                                    } else if (seq.equals("[H") || seq.equals("[1~") || seq.equals("OH")) {
                                        cur[0] = 0; redraw.run();
                                    } else if (seq.endsWith("F") || seq.equals("[4~") || seq.equals("OF")) {
                                        cur[0] = lineBuf.size(); redraw.run();
                                    } else if (seq.equals("[3~")) {
                                        delAt.run();
                                    }
                                }
                                continue;
                            }
                            if (c == 27) { inEsc[0] = true; esc.setLength(0); continue; }

                            if (c == 13 || c == 10) {
                                String line = new String(lineBuf.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
                                clearAll.run();
                                histIdx[0] = -1; histDraft[0] = "";
                                print(out, CRLF);
                                if (s.pendingAuth != null) {
                                    String res = CmdBasic.handlePending(s, line, eng);
                                    if (res != null && !res.isEmpty()) {
                                        print(out, res);
                                        if (!res.endsWith(" ")) print(out, CRLF);
                                    }
                                    prompt(out, s);
                                    continue;
                                }
                                if (hd[0] != null) {
                                    if (line.trim().equals(hd[1])) {
                                        boolean app = "1".equals(hdExtra[0]);
                                        String werr;
                                        if (app && Core.node(s, Core.abs(s, hd[0])) != null)
                                            werr = Core.append(s, Core.abs(s, hd[0]), hdBuf.toString());
                                        else
                                            werr = Core.write(s, Core.abs(s, hd[0]), hdBuf.toString());
                                        print(out, (werr == null ? "已写入 " + hd[0] : werr) + CRLF);
                                        hd[0] = null; hd[1] = null; hdExtra[0] = null; hdBuf.setLength(0);
                                    } else {
                                        hdBuf.append(line).append('\n');
                                    }
                                    prompt(out, s, hd[0] != null ? "> " : null);
                                    continue;
                                }
                                if (!line.trim().isEmpty()) {
                                    s.history.add(line.trim());
                                    java.util.regex.Matcher mt = java.util.regex.Pattern
                                            .compile("^(.*?)<<\\s*['\"]?(\\w+)['\"]?\\s*$").matcher(line.trim());
                                    boolean isHd = mt.matches();
                                    java.util.regex.Matcher tg = java.util.regex.Pattern
                                            .compile("(>>?)\\s*(\\S+)").matcher(isHd ? mt.group(1) : "");
                                    if (isHd && tg.find()) {
                                        hd[0] = tg.group(2); hd[1] = mt.group(2); hdBuf.setLength(0);
                                        hdExtra[0] = ">>".equals(tg.group(1)) ? "1" : null;
                                        print(out, "heredoc 模式：逐行输入内容，最后输入 " + hd[1] + " 结束" + CRLF);
                                        prompt(out, s, "> ");
                                        continue;
                                    }
                                    try {
                                        String o = eng.runLine(s, line.trim());
                                        print(out, o == null ? "" : o.replace("\n", CRLF));
                                    } catch (Exception ex) {
                                        print(out, (ex.getMessage() == null ? "命令执行出错" : ex.getMessage()) + CRLF);
                                    }
                                    /* clear：真终端清屏（光标归位 + 清屏 + 清滚动缓冲） */
                                    if (s.extra.containsKey("clear")) {
                                        s.extra.remove("clear");
                                        print(out, "\u001b[H\u001b[2J\u001b[3J");
                                    }
                                    if (s.pendingAuth != null) continue;
                                }
                                if (s.extra.containsKey("exit") || s.extra.containsKey("shutdown") || s.extra.containsKey("reboot")) {
                                    print(out, "logout" + CRLF);
                                    cb.onExit(0);
                                    return;
                                }
                                prompt(out, s);
                            } else if (c == 3) {
                                clearAll.run();
                                hd[0] = null; hd[1] = null;
                                print(out, "^C" + CRLF);
                                prompt(out, s);
                            } else if (c == 1) {
                                cur[0] = 0; redraw.run();
                            } else if (c == 5) {
                                cur[0] = lineBuf.size(); redraw.run();
                            } else if (c == 21) {
                                byte[] all = lineBuf.toByteArray();
                                byte[] nb = java.util.Arrays.copyOfRange(all, cur[0], all.length);
                                clearAll.run();
                                try { lineBuf.write(nb); } catch (Exception ignore) { }
                                redraw.run();
                            } else if (c == 11) {
                                byte[] all = java.util.Arrays.copyOfRange(lineBuf.toByteArray(), 0, cur[0]);
                                clearAll.run();
                                try { lineBuf.write(all); } catch (Exception ignore) { }
                                redraw.run();
                            } else if (c == 127 || c == 8) {
                                delBefore.run();
                            } else {
                                byte[] all = lineBuf.toByteArray();
                                byte[] nb = new byte[all.length + 1];
                                System.arraycopy(all, 0, nb, 0, cur[0]);
                                nb[cur[0]] = (byte) c;
                                System.arraycopy(all, cur[0], nb, cur[0] + 1, all.length - cur[0]);
                                lineBuf.reset();
                                try { lineBuf.write(nb); } catch (Exception ignore) { }
                                cur[0]++;
                                redraw.run();
                            }
                        }
                    }
                    cb.onExit(0);
                } catch (Exception e) {
                    cb.onExit(1);
                }
            }, "ssh-shell-" + user);
            thread.start();
        }

        @Override
        public void destroy(ChannelSession channel) { if (thread != null) thread.interrupt(); }
    }

    /* ================= 单命令执行（ssh host 'ls -l'） ================= */
    static class ExecCommand implements Command {
        private final String line;
        private OutputStream out, err;
        private org.apache.sshd.server.ExitCallback cb;

        ExecCommand(String line) { this.line = line; }

        @Override
        public void setInputStream(InputStream in) { }
        @Override
        public void setOutputStream(OutputStream o) { this.out = o; }
        @Override
        public void setErrorStream(OutputStream e) { this.err = e; }
        @Override
        public void setExitCallback(org.apache.sshd.server.ExitCallback cb) { this.cb = cb; }

        @Override
        public void start(ChannelSession channel, Environment env) throws IOException {
            String user = channel.getSession().getUsername();
            Engine eng = new Engine();
            Core.Session s = newSession(user, CmdBasic.uidOf(user));
            String o = eng.runLine(s, line);
            print(out, o == null ? "" : o);
            /* clear：非交互式执行同样发清屏序列 */
            if (s.extra.containsKey("clear")) {
                s.extra.remove("clear");
                print(out, "\u001b[H\u001b[2J");
            }
            cb.onExit(s.lastStatus);
        }

        @Override
        public void destroy(ChannelSession channel) { }
    }

    static Core.Session newSession(String user, int uid) {
        Core.Session s = new Core.Session();
        s.user = user;
        s.uid = Math.max(uid, 1);
        s.cwd = Core.comps("/home/" + user);
        s.env.put("PATH", "/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin");
        return s;
    }

    static String promptString(Core.Session s, String override) {
        if (override != null) return override;
        String dir = Core.homeRel(s, Parser.absOf(s));
        return "\u001b[01;32m" + s.user + "@cloudos\u001b[00m:\u001b[01;34m" + dir + "\u001b[00m$ ";
    }

    static void prompt(OutputStream out, Core.Session s) throws IOException { prompt(out, s, null); }

    static void prompt(OutputStream out, Core.Session s, String override) throws IOException {
        print(out, promptString(s, override));
    }

    static void print(OutputStream out, String text) throws IOException {
        if (out != null && text != null) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
            out.flush();   // 立即送达客户端，避免提示符/输出延迟
        }
    }
}
