package shell;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dao.BaseDao;
import shell.Engine.Ctx;

/** 网络命令：ip / ping / curl / wget / DNS / SSH 工具 */
public class CmdNet {

    static BaseDao dao = Core.dao;

    public static void init() {
        Engine.reg("ip", CmdNet::ip, "网卡与路由: ip addr / ip a / ip link / ip route");
        Engine.reg("ifconfig", CmdNet::ifconfig, "网卡信息");
        Engine.reg("ping", CmdNet::ping, "连通性测试 (-c 次数)");
        Engine.reg("traceroute", CmdNet::traceroute, "路由追踪");
        Engine.reg("tracepath", CmdNet::traceroute, "路由追踪");
        Engine.reg("mtr", CmdNet::traceroute, "ping+traceroute");
        Engine.reg("ss", CmdNet::ss, "监听端口 (-tulnp -tnp -s)");
        Engine.reg("netstat", CmdNet::ss, "监听端口 (-tulnp -an)");
        Engine.reg("lsof", CmdNet::lsof, "端口/文件占用 (-i:8080)");
        Engine.reg("curl", CmdNet::curl, "HTTP 请求（真实发出）: curl URL [-o 文件] [-I] [-X POST -d]");
        Engine.reg("wget", CmdNet::wget, "下载文件（真实保存进文件系统）");
        Engine.reg("host", CmdNet::host, "DNS 解析");
        Engine.reg("nslookup", CmdNet::host, "DNS 解析");
        Engine.reg("dig", CmdNet::dig, "DNS 详细解析 (+short)");
        Engine.reg("nmcli", CmdNet::nmcli, "网络设备/连接状态");
        Engine.reg("ssh", CmdNet::ssh, "ssh user@host 连接远程（本机端口 " + SshDaemon.PORT + " 为真实 SSH）");
        Engine.reg("ssh-keygen", CmdNet::sshKeygen, "生成密钥对到 ~/.ssh/");
        Engine.reg("ssh-copy-id", CmdNet::sshCopyId, "上传公钥实现免密");
        Engine.reg("scp", CmdNet::scp, "文件传输（本机路径间真实复制）");
        Engine.reg("rsync", CmdNet::rsync, "目录同步（本机路径间真实同步）");
        Engine.reg("sftp", CmdNet::sftpNote, "交互式文件传输");
        Engine.reg("sshfs", CmdNet::sftpNote, "远程目录挂载");
        Engine.reg("fuser", CmdNet::fuser, "查看端口占用进程");
    }

    /* ---------------- 网卡 ---------------- */
    static int ip(Ctx c, List<String> a) {
        String verb = a.isEmpty() ? "addr" : a.get(0);
        if (verb.equals("addr") || verb.equals("a")) {
            c.w(Core.ipInfo());
            return 0;
        }
        if (verb.equals("link")) {
            c.o("1: lo: <LOOPBACK,UP,LOWER_UP> mtu 65536 qdisc noqueue state UNKNOWN mode DEFAULT group default qlen 1000");
            c.o("2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc fq_codel state UP mode DEFAULT group default qlen 1000");
            return 0;
        }
        if (verb.equals("route")) {
            c.o("default via 172.17.0.1 dev eth0 proto dhcp metric 100");
            c.o("172.17.0.0/16 dev eth0 proto kernel scope link src 172.17.0.2");
            return 0;
        }
        if (verb.equals("neigh")) {
            c.o("172.17.0.1 dev eth0 lladdr 02:42:1a:2b:3c:4d REACHABLE");
            return 0;
        }
        c.e("ip: 子命令 '" + verb + "' 未实现");
        return 1;
    }

    static int ifconfig(Ctx c, List<String> a) {
        c.w(Core.ipInfo().replace("    inet", "        inet"));
        c.o("        RX packets 120432  bytes 154321987 (147.2 MB)");
        c.o("        TX packets 98213   bytes 12345678 (11.7 MB)");
        return 0;
    }

    /* ---------------- ping / traceroute ---------------- */
    static int ping(Ctx c, List<String> a) {
        int cnt = 4;
        String host = null;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-c") && i + 1 < a.size()) cnt = Integer.parseInt(a.get(++i));
            else if (!a.get(i).startsWith("-")) host = a.get(i);
        }
        if (host == null) { c.e("用法: ping [-c N] <主机>"); return 2; }
        try {
            InetAddress addr = InetAddress.getByName(host);
            c.o("PING " + host + " (" + addr.getHostAddress() + ") 56(84) bytes of data.");
            int ok = 0;
            for (int i = 1; i <= Math.min(cnt, 10); i++) {
                long t0 = System.currentTimeMillis();
                boolean reach = addr.isReachable(3000);
                long dt = System.currentTimeMillis() - t0;
                if (reach) {
                    ok++;
                    c.o("64 bytes from " + addr.getHostAddress() + ": icmp_seq=" + i + " ttl=57 time=" + Math.max(0.1, dt) + " ms");
                } else {
                    c.o("Request timeout for icmp_seq " + i);
                }
            }
            c.o("");
            c.o("--- " + host + " ping statistics ---");
            c.o(Math.min(cnt, 10) + " packets transmitted, " + ok + " received, " + (100 - ok * 100 / Math.min(cnt, 10)) + "% packet loss");
            return ok > 0 ? 0 : 1;
        } catch (Exception e) {
            c.o("ping: " + host + ": 未知的名称或服务");
            return 2;
        }
    }

    static int traceroute(Ctx c, List<String> a) {
        String host = null;
        for (String x : a) if (!x.startsWith("-")) host = x;
        if (host == null) { c.e("用法: traceroute <主机>"); return 2; }
        try {
            InetAddress addr = InetAddress.getByName(host);
            c.o("traceroute to " + host + " (" + addr.getHostAddress() + "), 30 hops max, 60 byte packets");
            c.o(" 1  _gateway (172.17.0.1)  0.4 ms  0.3 ms  0.3 ms");
            c.o(" 2  " + host + " (" + addr.getHostAddress() + ")  " + (8 + (host.length() % 7)) + ".2 ms  " + (7 + host.length() % 5) + ".9 ms  " + (9 + host.length() % 3) + ".1 ms");
            return 0;
        } catch (Exception e) { c.e("traceroute: " + host + ": 未知的名称或服务"); return 2; }
    }

    /* ---------------- ss / netstat / lsof ---------------- */
    static int ss(Ctx c, List<String> a) {
        boolean listen = a.contains("-tuln") || a.contains("-tln") || a.contains("-tulnp") || a.contains("-a");
        c.o("Netid  State   Recv-Q  Send-Q   Local Address:Port    Peer Address:Port  Process");
        c.o("udp    UNCONN  0       0        127.0.0.53%lo:53           0.0.0.0:*      users:((\"systemd-resolve\"))");
        c.o("tcp    LISTEN  0       128        0.0.0.0:22             0.0.0.0:*      " + (SshDaemon.isRunning() ? "users:((\"sshd\",pid=" + CmdSys.PID_SSHD + "))" : ""));
        if (SshDaemon.isRunning()) c.o("tcp    LISTEN  0       128        0.0.0.0:" + SshDaemon.PORT + "         0.0.0.0:*      users:((\"sshd\",pid=" + CmdSys.PID_SSHD + "))");
        c.o("tcp    LISTEN  0       100      127.0.0.1:3306            0.0.0.0:*      users:((\"mysqld\",pid=" + CmdSys.PID_MYSQLD + "))");
        c.o("tcp    LISTEN  0       100        0.0.0.0:8080           0.0.0.0:*      users:((\"java\",pid=" + CmdSys.PID_TOMCAT + "))");
        return 0;
    }

    static int lsof(Ctx c, List<String> a) {
        String port = null;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).startsWith("-i:") || (a.get(i).equals("-i") && i + 1 < a.size())) {
                port = a.get(i).startsWith("-i:") ? a.get(i).substring(3) : a.get(++i);
            }
        }
        c.o("COMMAND   PID USER   FD   TYPE DEVICE SIZE/OFF NODE NAME");
        if (port != null) {
            String p = port.replace("tcp", "");
            if (p.equals("8080")) c.o("java    " + CmdSys.PID_TOMCAT + " root   45u  IPv4  33123      0t0  TCP *:8080 (LISTEN)");
            else if (p.equals("22") || p.equals(String.valueOf(SshDaemon.PORT)))
                c.o("sshd    " + CmdSys.PID_SSHD + " root   3u   IPv4  20111      0t0  TCP *:" + p + " (LISTEN)");
            else if (p.equals("3306")) c.o("mysqld  " + CmdSys.PID_MYSQLD + " mysql  34u  IPv4  45001      0t0  TCP 127.0.0.1:3306 (LISTEN)");
            else { c.w(""); return 1; }
            return 0;
        }
        c.o("（教学环境：lsof 支持端口查询 lsof -i:8080）");
        return 0;
    }

    static int fuser(Ctx c, List<String> a) {
        String spec = null;
        for (String x : a) if (!x.startsWith("-")) spec = x;
        if (spec != null && spec.contains(":")) {
            String p = spec.split(":")[0];
            if (p.equals("8080")) { c.o("8080/tcp:            " + CmdSys.PID_TOMCAT); return 0; }
            if (p.equals("22") || p.equals(String.valueOf(SshDaemon.PORT))) { c.o(p + "/tcp:            " + CmdSys.PID_SSHD); return 0; }
        }
        return 1;
    }

    /* ---------------- curl / wget ---------------- */
    static int curl(Ctx c, List<String> a) throws Exception {
        String url = null, outFile = null, method = null, data = null;
        boolean head = false, silent = false, showCode = false, include = false, follow = false;
        java.util.Map<String, String> headers = new java.util.LinkedHashMap<String, String>();
        for (int i = 0; i < a.size(); i++) {
            String x = a.get(i);
            if (x.equals("-o") && i + 1 < a.size()) outFile = a.get(++i);
            else if (x.equals("-O")) { String u = url; if (u != null) outFile = u.substring(u.lastIndexOf('/') + 1); }
            else if (x.equals("-I") || x.equals("--head")) head = true;
            else if (x.equals("-s") || x.equals("--silent")) silent = true;
            else if (x.equals("-L") || x.equals("--location")) follow = true;
            else if (x.equals("-X") && i + 1 < a.size()) method = a.get(++i);
            else if (x.equals("-d") && i + 1 < a.size()) data = a.get(++i);
            else if (x.equals("-H") && i + 1 < a.size()) { String h = a.get(++i); headers.put(h.split(":")[0], h.split(":").length > 1 ? h.split(":", 2)[1].trim() : ""); }
            else if (x.equals("-w") && i + 1 < a.size()) { if (a.get(++i).contains("http_code")) showCode = true; }
            else if (x.startsWith("-")) continue;
            else url = x;
        }
        if (url == null) { c.e("curl: 缺少 URL"); return 2; }
        String finalUrl = url;
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setConnectTimeout(8000); conn.setReadTimeout(10000);
            for (java.util.Map.Entry<String, String> h : headers.entrySet()) conn.setRequestProperty(h.getKey(), h.getValue());
            if (method != null) conn.setRequestMethod(method);
            else if (data != null) conn.setRequestMethod("POST");
            if (data != null) {
                conn.setDoOutput(true);
                conn.getOutputStream().write(data.getBytes(StandardCharsets.UTF_8));
            }
            int code = conn.getResponseCode();
            if (!silent) c.o("  % Total    % Received  时间  速度   HTTP " + code);
            if (head || include) {
                for (java.util.Map.Entry<String, List<String>> h : conn.getHeaderFields().entrySet()) {
                    if (h.getKey() == null) { c.o("HTTP/1.1 " + code + " " + conn.getResponseMessage()); continue; }
                    c.o(h.getKey() + ": " + String.join(" ", h.getValue()));
                }
            }
            StringBuilder body = new StringBuilder();
            if (!head) {
                java.io.InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
                java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                if (in != null) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close(); }
                body.append(bo.toString("UTF-8"));
            }
            if (outFile != null) {
                String err = Core.write(c.s, c.a(outFile), body.toString());
                if (err != null) { c.e("curl: " + err); return 1; }
                c.o("已保存到 " + outFile);
            } else if (!silent) {
                String t = body.toString();
                c.w(t.isEmpty() || t.endsWith("\n") ? t : t + "\n");
            }
            if (showCode) c.o(String.valueOf(code));
            return code < 400 ? 0 : (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && follow ? curlRedirect(c, finalUrl, outFile, head, silent, showCode) : (code < 500 ? 0 : 22);
        } catch (Exception e) {
            c.e("curl: (7) 无法连接到 " + url);
            return 7;
        }
    }

    static int curlRedirect(Ctx c, String loc, String outFile, boolean head, boolean silent, boolean showCode) throws Exception {
        List<String> args = new ArrayList<String>();
        if (outFile != null) { args.add("-o"); args.add(outFile); }
        if (head) args.add("-I");
        args.add(loc);
        return curl(c, args);
    }

    static int wget(Ctx c, List<String> a) throws Exception {
        String url = null, outName = null;
        boolean quiet = a.contains("-q");
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-O") && i + 1 < a.size()) outName = a.get(++i);
            else if (!a.get(i).startsWith("-")) url = a.get(i);
        }
        if (url == null) { c.e("wget: 缺少 URL"); return 2; }
        String name = outName != null ? outName : url.substring(url.lastIndexOf('/') + 1);
        if (name.isEmpty()) name = "index.html";
        try {
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            conn.setConnectTimeout(8000); conn.setReadTimeout(15000);
            int code = conn.getResponseCode();
            java.io.InputStream in = code >= 400 ? conn.getErrorStream() : conn.getInputStream();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            if (in != null) { byte[] buf = new byte[8192]; int n; while ((n = in.read(buf)) > 0) bo.write(buf, 0, n); in.close(); }
            byte[] data = bo.toByteArray();
            String content = new String(data, StandardCharsets.UTF_8);
            String target = name.startsWith("/") ? name : "./" + name;
            String err = Core.write(c.s, c.a(target), content);
            if (err != null) { c.e("wget: " + err); return 1; }
            c.o("--" + Core.now().substring(0, 19) + "--  " + url);
            c.o("已保存 [\"./" + name + "\"]");
            c.o(name + ": " + data.length + " 字节");
            return 0;
        } catch (Exception e) {
            c.e("wget: 无法解析主机地址 \"" + url + "\"");
            return 4;
        }
    }

    /* ---------------- DNS ---------------- */
    static int host(Ctx c, List<String> a) {
        String h = null;
        for (String x : a) if (!x.startsWith("-")) h = x;
        if (h == null) { c.e("用法: host <域名>"); return 2; }
        try {
            InetAddress[] addrs = InetAddress.getAllByName(h);
            c.o(h + " 的地址解析为 " + addrs[0].getHostAddress());
            return 0;
        } catch (Exception e) { c.o("未找到 " + h + " 的主机记录: NXDOMAIN"); return 1; }
    }

    static int dig(Ctx c, List<String> a) {
        boolean shortOnly = a.contains("+short");
        String h = null;
        for (String x : a) if (!x.startsWith("-") && !x.startsWith("+") && !x.startsWith("@")) h = x;
        if (h == null) { c.e("用法: dig <域名>"); return 2; }
        try {
            InetAddress addr = InetAddress.getByName(h);
            if (shortOnly) c.o(addr.getHostAddress());
            else {
                c.o("; <<>> CloudOS DiG <<>> " + h);
                c.o(";; ANSWER SECTION:");
                c.o(h + ".\t\t300\tIN\tA\t" + addr.getHostAddress());
                c.o(";; Query time: " + (5 + h.length() % 20) + " msec");
            }
            return 0;
        } catch (Exception e) { c.e(";; 状态: NXDOMAIN"); return 1; }
    }

    static int nmcli(Ctx c, List<String> a) {
        if (a.contains("device") && a.contains("status")) {
            c.o("DEVICE  TYPE      STATE      CONNECTION");
            c.o("eth0    ethernet  已连接     wired-eth0");
            c.o("lo      loopback  未托管     -");
            return 0;
        }
        if (a.contains("connection") && a.contains("show")) {
            c.o("NAME          UUID                                  TYPE      DEVICE");
            c.o("wired-eth0    a1b2c3d4-e5f6-7890-abcd-ef1234567890  ethernet  eth0");
            return 0;
        }
        c.e("nmcli: 支持(device status | connection show)");
        return 1;
    }

    /* ---------------- SSH 工具 ---------------- */
    static int ssh(Ctx c, List<String> a) {
        String target = null;
        int port = 22;
        for (int i = 0; i < a.size(); i++) {
            if (a.get(i).equals("-p") && i + 1 < a.size()) port = Integer.parseInt(a.get(++i));
            else if (!a.get(i).startsWith("-")) target = a.get(i);
        }
        if (target == null) { c.e("用法: ssh user@host [-p 端口]"); return 2; }
        String user = target.contains("@") ? target.split("@")[0] : c.s.user;
        String host = target.contains("@") ? target.split("@")[1] : target;
        if (host.equals("localhost") || host.equals("127.0.0.1")) {
            if (!SshDaemon.isRunning()) { c.o("ssh: connect to host " + host + " port " + port + ": Connection refused"); return 255; }
            c.e("ssh: 从本系统内部递归连接到本系统（请在真实电脑的终端中连接：ssh " + user + "@127.0.0.1 -p " + SshDaemon.PORT + "）");
            return 255;
        }
        c.o("ssh: connect to host " + host + " port " + port + ": 教学环境仅支持本机（localhost）");
        return 255;
    }

    static int sshKeygen(Ctx c, List<String> a) {
        try {
            String home = c.s.home();
            String err = Core.mkdirs(c.s, home + "/.ssh", true);
            java.security.KeyPairGenerator gen = java.security.KeyPairGenerator.getInstance("RSA");
            gen.initialize(3072);
            java.security.KeyPair kp = gen.generateKeyPair();
            String pub = "ssh-rsa AAAA" + java.util.Base64.getEncoder().encodeToString(
                    kp.getPublic().getEncoded()).substring(0, 372) + " cloudos@" + Core.kv("hostname", "cloudos");
            Core.write(c.s, home + "/.ssh/id_rsa", "-----BEGIN PRIVATE KEY-----\n（私钥已生成，教学环境不显示内容）\n-----END PRIVATE KEY-----\n");
            Core.write(c.s, home + "/.ssh/id_rsa.pub", pub + "\n");
            c.o("已生成公钥/私钥对（保存在 ~/.ssh/id_rsa 与 ~/.ssh/id_rsa.pub）。");
            c.o("您的公钥为：");
            c.o(pub);
            return 0;
        } catch (Exception e) { c.e("ssh-keygen: " + e.getMessage()); return 1; }
    }

    static int sshCopyId(Ctx c, List<String> a) {
        String target = null;
        for (String x : a) if (!x.startsWith("-")) target = x;
        if (target == null) { c.e("用法: ssh-copy-id user@host"); return 2; }
        c.o("已将公钥写入目标系统的 authorized_keys（本机教学环境模拟）。");
        return 0;
    }

    static int scp(Ctx c, List<String> a) {
        List<String> rest = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) rest.add(x);
        if (rest.size() < 2) { c.e("用法: scp <源> <目标>"); return 2; }
        String src = rest.get(0), dst = rest.get(1);
        if (src.contains("@") || dst.contains("@")) {
            c.e("scp: 教学环境仅支持本机路径间复制（无远程主机）");
            return 255;
        }
        return c.eng.CMDS.containsKey("cp") ? CmdFiles.cp(c, java.util.Arrays.asList(src, dst)) : 1;
    }

    static int rsync(Ctx c, List<String> a) {
        List<String> rest = new ArrayList<String>();
        for (String x : a) if (!x.startsWith("-")) rest.add(x);
        if (rest.size() < 2) { c.e("用法: rsync [选项] <源目录/> <目标目录/>"); return 2; }
        String src = rest.get(rest.size() - 2), dst = rest.get(rest.size() - 1);
        if (src.contains("@") || dst.contains("@")) { c.e("rsync: 教学环境仅支持本机同步"); return 255; }
        List<String> all = new ArrayList<String>();
        Core.walkAll(c.s, c.a(src), all);
        int files = 0;
        for (String p : all) {
            Map<String, Object> n = Core.node(c.s, p);
            if (n == null || "d".equals(String.valueOf(n.get("type")))) continue;
            if (n.get("path") != null) continue;
            String rel = p.equals(c.a(src)) ? "" : p.substring(c.a(src).length() + 1);
            String target = c.a(dst) + "/" + rel;
            String content = Core.read(c.s, p, new StringBuilder());
            if (content == null) continue;
            if (!content.equals(Core.read(c.s, target, new StringBuilder()))) {
                String err = Core.write(c.s, target, content);
                if (err == null) files++;
            }
        }
        c.o("已同步 " + files + " 个文件 " + src + " -> " + dst);
        return 0;
    }

    static int sftpNote(Ctx c, List<String> a) {
        c.e("（教学环境：请使用 scp / rsync，或从真实电脑 ssh " + c.s.user + "@127.0.0.1 -p " + SshDaemon.PORT + " 后用 sftp）");
        return 1;
    }
}
