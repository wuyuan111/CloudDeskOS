package shell;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.sun.management.OperatingSystemMXBean;

import dao.BaseDao;

/**
 * Shell 核心层：会话状态、虚拟文件系统（用户树 + 系统树）、特殊文件、系统信息。
 * 路径模型：
 *   /home/<user>/...  ->  fsnode(user_id=<uid>, parent 树根为 0)，即图形界面的主目录
 *   其他路径（/etc /var /usr /tmp ...） ->  fsnode(user_id=0) 的系统树
 *   /proc/* /etc/passwd /etc/group /etc/shadow -> 动态合成
 */
public class Core {

    public static final BaseDao dao = new BaseDao();

    private static volatile long shutdownAt;
    private static volatile boolean shutdownReboot;

    public static synchronized void scheduleShutdown(long at, boolean reboot) {
        shutdownAt = at;
        shutdownReboot = reboot;
    }

    public static synchronized boolean cancelShutdown() {
        boolean pending = shutdownAt > 0;
        shutdownAt = 0;
        shutdownReboot = false;
        return pending;
    }

    /** 返回 0=无事件，1=关机，2=重启；到期后只触发一次。 */
    public static synchronized int consumeShutdown() {
        if (shutdownAt <= 0 || System.currentTimeMillis() < shutdownAt) return 0;
        int event = shutdownReboot ? 2 : 1;
        shutdownAt = 0;
        return event;
    }

    /* ================= 会话 ================= */
    public static class Session {
        public int uid;
        public String user;
        public List<String> cwd = new ArrayList<String>();          // 相对系统树根（/home/<user> 用 home 前缀表示）
        public LinkedHashMap<String, String> env = new LinkedHashMap<String, String>();
        public LinkedHashMap<String, String> aliases = new LinkedHashMap<String, String>();
        public List<String> history = new ArrayList<String>();
        public int lastStatus = 0;
        public String prevDir = "/";                                 // cd -
        public boolean sudoOk = false;
        public String pendingAuth = null;                            // "sudo:命令" / "su:用户" 等待密码
        public String pendingAuthData = null;
        public long loginAt = System.currentTimeMillis();
        public Map<String, Object> extra = new LinkedHashMap<String, Object>();
        /** su 切换栈：exit 时逐层返回上一身份 */
        public java.util.ArrayList<Map<String, String>> suStack = new java.util.ArrayList<Map<String, String>>();

        public String home() { return "/home/" + user; }
    }

    /* ================= 路径 ================= */

    /** 解析 ~ . .. 与相对路径，返回规范绝对路径（不含尾部 /） */
    public static String abs(Session s, String p) {
        if (p == null || p.isEmpty()) p = ".";
        if (p.startsWith("~")) p = s.home() + p.substring(1);
        List<String> base;
        if (p.startsWith("/")) base = new ArrayList<String>();
        else base = new ArrayList<String>(s.cwd);
        for (String seg : p.split("/")) {
            if (seg.isEmpty() || seg.equals(".")) continue;
            if (seg.equals("..")) { if (!base.isEmpty()) base.remove(base.size() - 1); continue; }
            base.add(seg);
        }
        StringBuilder b = new StringBuilder();
        for (String seg : base) b.append('/').append(seg);
        return b.length() == 0 ? "/" : b.toString();
    }

    public static List<String> comps(String abs) {
        List<String> l = new ArrayList<String>();
        for (String seg : abs.split("/")) if (!seg.isEmpty()) l.add(seg);
        return l;
    }

    public static String homeRel(Session s, String abs) {
        String h = s.home();
        if (abs.equals(h)) return "~";
        if (abs.startsWith(h + "/")) return "~" + abs.substring(h.length());
        return abs;
    }

    /** 是否属于当前用户主目录树 */
    public static boolean inHome(Session s, String abs) {
        return abs.equals(s.home()) || abs.startsWith(s.home() + "/");
    }

    /** 主目录树相对组件（去掉 /home/<user> 前缀），根为空表 */
    public static List<String> homeComps(Session s, String abs) {
        String r = abs.equals(s.home()) ? "" : abs.substring(s.home().length() + 1);
        return comps(r);
    }

    /* ================= 节点访问 ================= */

    private static String P(Object v) { return v == null ? null : String.valueOf(v); }
    private static int I(Object v) { return v == null ? 0 : ((Number) v).intValue(); }
    private static long L(Object v) { return v == null ? 0 : ((Number) v).longValue(); }

    /** 按路径取节点（目录返回 Map；不存在返回 null）。合成文件即时生成。 */
    public static Map<String, Object> node(Session s, String abs) {
        String synth = synthContent(s, abs);
        if (synth != null) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", -1); m.put("name", comps(abs).isEmpty() ? "/" : comps(abs).get(comps(abs).size() - 1));
            m.put("type", "f"); m.put("content", synth);
        m.put("fsize", (long) synth.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
            m.put("perms", "644"); m.put("parent_id", 0);
            return m;
        }
        if (abs.equals("/")) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("id", 0); m.put("name", "/"); m.put("type", "d"); m.put("perms", "755");
            m.put("parent_id", -1); m.put("fsize", 4096);
            return m;
        }
        if (inHome(s, abs)) {
            List<String> cs = homeComps(s, abs);
            if (cs.isEmpty()) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("id", 0); m.put("name", s.user); m.put("type", "d"); m.put("perms", "755");
                m.put("parent_id", 0); m.put("fsize", 4096);
                return m;
            }
            return walk(s.uid, cs);
        }
        return walk(0, comps(abs));
    }

    public static Map<String, Object> walk(int uid, List<String> cs) {
        long parent = 0;
        Map<String, Object> cur = null;
        for (int i = 0; i < cs.size(); i++) {
            List<Map<String, Object>> kids = dao.select(
                "SELECT id,name,type,content,path,fsize,deleted,perms,link_target,parent_id FROM fsnode " +
                "WHERE user_id=? AND parent_id=? AND deleted='n'", new Object[]{ uid, parent });
            Map<String, Object> hit = null;
            for (Map<String, Object> k : kids) if (cs.get(i).equals(P(k.get("name")))) { hit = k; break; }
            if (hit == null) return null;
            cur = hit;
            parent = I(hit.get("id"));
        }
        return cur;
    }

    /** 列子节点（绝对路径必须是目录） */
    public static List<Map<String, Object>> kids(Session s, String abs) {
        if (abs.equals("/")) {
            return dao.select("SELECT id,name,type,content,path,fsize,deleted,perms,link_target,parent_id " +
                    "FROM fsnode WHERE user_id=0 AND parent_id=0 AND deleted='n' ORDER BY type DESC,name",
                    new Object[]{});
        }
        if (abs.equals("/home")) {
            List<Map<String, Object>> users = dao.select("SELECT username FROM user ORDER BY id", new Object[]{});
            List<Map<String, Object>> homes = new ArrayList<Map<String, Object>>();
            for (Map<String, Object> u : users) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                m.put("id", -2); m.put("name", String.valueOf(u.get("username")));
                m.put("type", "d"); m.put("perms", "755"); m.put("fsize", 4096L); m.put("deleted", "n");
                homes.add(m);
            }
            return homes;
        }
        int treeUid = inHome(s, abs) ? s.uid : 0;
        List<String> cs = inHome(s, abs) ? homeComps(s, abs) : comps(abs);
        long parentId = 0;
        if (!cs.isEmpty()) {
            Map<String, Object> n = walk(treeUid, cs);
            if (n == null || !"d".equals(P(n.get("type")))) return new ArrayList<Map<String, Object>>();
            parentId = I(n.get("id"));
        }
        List<Map<String, Object>> list = dao.select("SELECT id,name,type,content,path,fsize,deleted,perms,link_target,parent_id " +
                "FROM fsnode WHERE user_id=? AND parent_id=? AND deleted='n' ORDER BY type DESC,name",
                new Object[]{ treeUid, parentId });
        /* 合成文件（/etc/passwd、/etc/sudoers、/proc/*）的真实内容由 synthContent 决定，
           这里用合成内容覆盖 fsize，避免 ls -l 显示的大小与 cat/wc 不一致 */
        String dirAbs = cs.isEmpty() ? "/" : join(cs, cs.size());
        for (Map<String, Object> k : list) {
            String synth = synthContent(s, joinPath(dirAbs, String.valueOf(k.get("name"))));
            if (synth != null) {
                k.put("fsize", (long) synth.getBytes(java.nio.charset.StandardCharsets.UTF_8).length);
                k.put("content", synth);
            }
        }
        return list;
    }

    public static String parentOf(String abs) {
        int i = abs.lastIndexOf('/');
        return i <= 0 ? "/" : abs.substring(0, i);
    }

    public static String baseName(String abs) {
        if (abs.equals("/")) return "/";
        return abs.substring(abs.lastIndexOf('/') + 1);
    }

    /* ================= 读 / 写 ================= */

    public static boolean isLink(Map<String, Object> n) { return n != null && P(n.get("link_target")) != null; }

    /** 读文本内容；软链接自动跟随；二进制返回 null 并填 binPath */
    /** 读文件内容；因权限不足时返回 null（调用方用 canRead 区分） */
    public static String read(Session s, String abs, StringBuilder binPath) {
        Map<String, Object> n = node(s, abs);
        if (n == null) return null;
        if (!isLink(n) && !permHas(n, ownerOf(s, abs) ? 'u' : 'o', 'r')
                && !(s.sudoOk || s.uid == 0)) return null;
        if (isLink(n)) return read(s, abs(s, P(n.get("link_target"))), binPath);
        if (n.get("path") != null) { if (binPath != null) binPath.append(P(n.get("path"))); return null; }
        return n.get("content") == null ? "" : String.valueOf(n.get("content"));
    }

    /** 写文本（覆盖；不存在则创建）。返回错误或 null */
    /** 节点名合法性：长度、非法字符、. 与 ..  */
    public static String checkNodeName(String name) {
        if (name == null || name.trim().isEmpty()) return "名称不能为空";
        String n = name.trim();
        if (n.length() > 100) return "名称过长（最多 100 字符）";
        if (n.contains("/") || n.contains("\\")) return "名称不能包含斜杠";
        if (n.contains(":") || n.contains("*") || n.contains("?")
                || n.contains("\"") || n.contains("<") || n.contains(">") || n.contains("|"))
            return "名称含有非法字符";
        if (n.equals(".") || n.equals("..")) return "名称无效";
        return null;
    }
    public static String write(Session s, String abs, String content) {
        /* 文件名合法性校验：网页接口与终端重定向必须走同一套规则，
           否则 echo x > ~/a:b 这类命令会绕过 FsService.create 的校验 */
        String nameErr = checkNodeName(baseName(abs));
        if (nameErr != null) return nameErr;
        Map<String, Object> n = node(s, abs);
        if (n != null && isLink(n)) return write(s, abs(s, P(n.get("link_target"))), content);
        int treeUid = inHome(s, abs) ? s.uid : 0;
        List<String> cs = inHome(s, abs) ? homeComps(s, abs) : comps(abs);
        if (n != null && "d".equals(P(n.get("type")))) return abs + ": 是一个目录";
        if (n != null) {
            if (n.get("path") != null) return abs + ": 二进制文件不支持文本写入";
            long nodeId = I(n.get("id"));
            /* 合成节点（id<0，如 /etc/passwd、/proc/*）只读，不可写 */
            if (nodeId < 0) return abs + ": 只读文件系统（合成文件不可修改）";
            /* 覆盖已存在文件同样要检查写权限（否则可越权改系统文件） */
            if (!(s.sudoOk || s.uid == 0)) {
                Map<String, Object> host = n;
                if (!permHas(host, ownerOf(s, abs) ? 'u' : 'o', 'w')) {
                    return abs + ": 权限不够（请用 sudo）";
                }
            }
            long old = L(n.get("fsize"));
            /* fsize 必须按字节计（UTF-8 中文一个字 3 字节），否则大小/配额都会算错 */
            long byteLen = content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
            long delta = byteLen - old;
            if (treeUid != 0 && delta > 0 && !quota(treeUid, delta)) return "磁盘配额不足";
            int rows = dao.update("UPDATE fsnode SET content=?, fsize=? WHERE id=? AND user_id=?",
                    new Object[]{ content, byteLen, nodeId, treeUid });
            if (rows <= 0) return abs + ": 写入失败（记录未更新，请检查文件归属）";
            if (treeUid != 0) dao.update("UPDATE user SET used=used+? WHERE id=?", new Object[]{ delta, treeUid });
            return null;
        }
        Map<String, Object> p = node(s, parentOf(abs));
        if (p == null) return parentOf(abs) + ": 目录不存在";
        if (!"d".equals(P(p.get("type")))) return parentOf(abs) + ": 不是目录";
        String err = checkWritable(s, abs);
        if (err != null) return err;
        long insLen = content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        dao.update("INSERT INTO fsnode (user_id,parent_id,name,type,content,fsize,deleted,perms) VALUES (?,?,?,'f',?,?,'n','644')",
                new Object[]{ treeUid, I(p.get("id")), baseName(abs), content, insLen });
        if (treeUid != 0) dao.update("UPDATE user SET used=used+? WHERE id=?", new Object[]{ insLen, treeUid });
        return null;
    }

    /** 追加写 */
    public static String append(Session s, String abs, String content) {
        String old = read(s, abs, null);
        return write(s, abs, (old == null ? "" : old) + content);
    }

    /** 创建目录（含父目录）。返回错误或 null */
    public static String mkdirs(Session s, String abs, boolean parents) {
        List<String> cs = comps(abs);
        for (int i = 1; i <= cs.size(); i++) {
            String part = join(cs, i);
            Map<String, Object> n = node(s, part);
            if (n != null) {
                if (!"d".equals(P(n.get("type")))) return part + ": 文件已存在";
                continue;
            }
            if (!parents && i < cs.size()) return "无法创建目录 " + abs + ": 没有那个文件或目录";
            String err = checkWritable(s, part);
            if (err != null) return err;
            Map<String, Object> p = node(s, parentOf(part));
            int treeUid = inHome(s, part) ? s.uid : 0;
            int pid = p == null ? 0 : I(p.get("id"));
            dao.update("INSERT INTO fsnode (user_id,parent_id,name,type,fsize,deleted,perms) VALUES (?,?,?,'d',4096,'n','755')",
                    new Object[]{ treeUid, pid, baseName(part) });
        }
        return null;
    }

    private static String join(List<String> cs, int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append('/').append(cs.get(i));
        return b.toString();
    }

    /** 删除（trash=移入回收站，仅主目录树；否则彻底删除） */
    public static String delete(Session s, String abs, boolean trash) {
        Map<String, Object> n = node(s, abs);
        if (n == null) return baseName(abs) + ": 没有那个文件或目录";
        if (n.get("parent_id") != null && I(n.get("parent_id")) == -1) return "/: 不允许删除";
        String err = checkWritable(s, abs);
        if (err != null) return err;
        int treeUid = inHome(s, abs) ? s.uid : 0;
        /* 物理文件先收集，删库后再从磁盘移除 */
        List<String> diskPaths = new ArrayList<String>();
        long freed = collectTree(treeUid, I(n.get("id")), diskPaths);
        List<Long> ids = new ArrayList<Long>();
        collectIds(treeUid, I(n.get("id")), ids);
        for (Long id : ids) dao.update("DELETE FROM fsnode WHERE id=? AND user_id=?", new Object[]{ id, treeUid });
        for (String dp : diskPaths) removeDiskFile(dp);
        if (treeUid != 0) dao.update("UPDATE user SET used=used-? WHERE id=?", new Object[]{ Math.max(0, freed), treeUid });
        return null;
    }

    /** 递归收集子树全部节点 id（不限层级） */
    public static void collectIds(int uid, long id, List<Long> out) {
        out.add(id);
        List<Map<String, Object>> kids = dao.select(
            "SELECT id FROM fsnode WHERE user_id=? AND parent_id=? AND deleted='n'", new Object[]{ uid, id });
        for (Map<String, Object> k : kids) collectIds(uid, I(k.get("id")), out);
    }

    /** 递归统计子树大小，同时收集磁盘物理路径 */
    public static long collectTree(int uid, long id, List<String> diskPaths) {
        List<Map<String, Object>> row = dao.select(
            "SELECT type,fsize,path FROM fsnode WHERE user_id=? AND id=?", new Object[]{ uid, id });
        if (row.isEmpty()) return 0;
        Map<String, Object> n = row.get(0);
        long total = 0;
        if ("f".equals(P(n.get("type")))) total = L(n.get("fsize"));
        if (n.get("path") != null && !String.valueOf(n.get("path")).isEmpty()) {
            diskPaths.add(String.valueOf(n.get("path")));
        }
        List<Map<String, Object>> kids = dao.select(
            "SELECT id FROM fsnode WHERE user_id=? AND parent_id=? AND deleted='n'", new Object[]{ uid, id });
        for (Map<String, Object> k : kids) total += collectTree(uid, I(k.get("id")), diskPaths);
        return total;
    }

    /** 删除磁盘上的上传文件（失败忽略） */
    private static void removeDiskFile(String path) {
        try { new java.io.File(path).delete(); } catch (Exception ignore) { }
    }

    public static long treeSize(int uid, long id) {
        List<Map<String, Object>> row = dao.select("SELECT type,fsize FROM fsnode WHERE user_id=? AND id=?",
                new Object[]{ uid, id });
        if (row.isEmpty()) return 0;
        long total = "f".equals(P(row.get(0).get("type"))) ? L(row.get(0).get("fsize")) : 0;
        List<Map<String, Object>> kids = dao.select(
                "SELECT id FROM fsnode WHERE user_id=? AND parent_id=? AND deleted='n'", new Object[]{ uid, id });
        for (Map<String, Object> k : kids) total += treeSize(uid, I(k.get("id")));
        return total;
    }

    /** 递归列出树下全部路径 */
    public static void walkAll(Session s, String abs, List<String> out) {
        out.add(abs);
        Map<String, Object> n = node(s, abs);
        if (n == null || !"d".equals(P(n.get("type")))) return;
        for (Map<String, Object> k : kids(s, abs)) walkAll(s, joinPath(abs, P(k.get("name"))), out);
    }

    public static String joinPath(String a, String b) {
        return a.equals("/") ? "/" + b : a + "/" + b;
    }

    private static boolean quota(int uid, long delta) {
        List<Map<String, Object>> r = dao.select("SELECT quota,used FROM user WHERE id=?", new Object[]{ uid });
        if (r.isEmpty()) return false;
        return L(r.get(0).get("used")) + delta <= L(r.get(0).get("quota"));
    }

    /* ================= 权限 ================= */

    /** 返回错误信息，null 表示可写（用于写入/删除/创建检查） */
    public static String checkWritable(Session s, String abs) {
        Map<String, Object> p = node(s, parentOf(abs));
        if (p == null) return parentOf(abs) + ": 目录不存在";
        boolean sysTree = !inHome(s, abs) && !abs.equals(s.home());
        if (sysTree && !s.sudoOk) {
            // /tmp 与用户家目录内允许，其余系统树需要 sudo
            if (!abs.startsWith("/tmp/") && !abs.startsWith("/home/") && !abs.equals("/tmp")) {
                return "权限不足（对系统目录写入请使用 sudo）";
            }
        }
        if (s.sudoOk || s.uid == 0) return null;
        /* 目录自身或其父目录要有写位：属主看 u 位，其他看 o 位 */
        Map<String, Object> target = node(s, abs);
        Map<String, Object> host = target != null ? target : p;
        boolean own = ownerOf(s, abs);
        if (!permHas(host, own ? 'u' : 'o', 'w')) return "权限不够（请用 sudo）";
        return null;
    }

    /**
     * 解析三位权限串中的某一位。
     * who：'u' 属主 / 'g' 属组 / 'o' 其他。
     * 返回 'r'、'w'、'x' 或 '-'（无该位权限）。
     */
    private static char permsPerm(String p3, char who) {
        if (p3 == null || p3.length() < 3) p3 = "644";
        int idx = who == 'u' ? 0 : (who == 'g' ? 1 : 2);
        int v = 0;
        try { v = Character.digit(p3.charAt(idx), 10); } catch (Exception e) { return '-'; }
        if (v < 0) v = 6;
        if ((v & 4) != 0) return 'r';
        if ((v & 2) != 0) return 'w';
        if ((v & 1) != 0) return 'x';
        return '-';
    }

    /** 权限位测试：who 位是否拥有 r/w/x 中的某一种 */
    public static boolean permHas(Map<String, Object> n, char who, char what) {
        boolean d = "d".equals(n.get("type") == null ? "" : String.valueOf(n.get("type")));
        String p = n.get("perms") == null ? (d ? "755" : "644") : P(n.get("perms"));
        if (p.length() < 3) p = d ? "755" : "644";
        int idx = who == 'u' ? 0 : (who == 'g' ? 1 : 2);
        int v = Character.digit(p.charAt(idx), 10);
        if (v < 0) v = 0;
        int want = what == 'r' ? 4 : (what == 'w' ? 2 : 1);
        return (v & want) != 0;
    }

    /** 该路径是否属于当前用户（决定看属主位还是 other 位） */
    public static boolean ownerOf(Session s, String abs) {
        /* 家目录与 /tmp（1777 公共可写）都算当前用户可管理 */
        return inHome(s, abs) || abs.equals(s.home())
                || abs.startsWith("/tmp/") || abs.equals("/tmp")
                || abs.startsWith("/var/tmp/");
    }

    /** 读权限：root/sudo 一律放行；否则属主看 u 位、其他看 o 位 */
    public static boolean canRead(Session s, String abs) {
        if (s.sudoOk || s.uid == 0) return true;
        Map<String, Object> n = node(s, abs);
        if (n == null) return false;
        if (isLink(n)) return true;
        return permHas(n, ownerOf(s, abs) ? 'u' : 'o', 'r');
    }

    /** 目录进入/列出权限：需要读位（ls）或执行位（cd） */
    public static boolean canList(Session s, String abs) {
        if (s.sudoOk || s.uid == 0) return true;
        Map<String, Object> n = node(s, abs);
        if (n == null) return false;
        return permHas(n, ownerOf(s, abs) ? 'u' : 'o', 'r');
    }

    /** 目录穿越权限：需要执行位 */
    public static boolean canEnter(Session s, String abs) {
        if (s.sudoOk || s.uid == 0) return true;
        Map<String, Object> n = node(s, abs);
        if (n == null) return false;
        return permHas(n, ownerOf(s, abs) ? 'u' : 'o', 'x');
    }

    /** 设置权限位（gcc 输出可执行文件等） */
    public static void setPerms(Session s, String abs, String perms) {
        Map<String, Object> n = node(s, abs);
        if (n != null && n.get("id") != null && I(n.get("id")) > 0)
            dao.update("UPDATE fsnode SET perms=? WHERE id=?", new Object[]{ perms, I(n.get("id")) });
    }

    public static String permStr(Map<String, Object> n) {
        String p = n.get("perms") == null ? "644" : P(n.get("perms"));
        if (p.length() < 3) p = "644";
        boolean dir = "d".equals(P(n.get("type")));
        boolean link = isLink(n);
        StringBuilder b = new StringBuilder();
        b.append(link ? "l" : dir ? "d" : "-");
        String[] names = { "rwx", "rwx", "rwx" };
        for (int g = 0; g < 3; g++) {
            int bit = Character.getNumericValue(p.charAt(g));
            b.append((bit & 4) != 0 ? 'r' : '-').append((bit & 2) != 0 ? 'w' : '-').append((bit & 1) != 0 ? 'x' : '-');
        }
        return b.toString();
    }

    public static String sizeStr(long v) {
        if (v < 1024) return v + "";
        if (v < 1024 * 1024) return String.format("%.1fK", v / 1024.0);
        if (v < 1024L * 1024 * 1024) return String.format("%.1fM", v / 1024.0 / 1024);
        return String.format("%.1fG", v / 1024.0 / 1024 / 1024);
    }

    /* ================= 系统树初始化 ================= */

    public static synchronized void initSystemTree() {
        /* 幂等：缺哪个补哪个（防止系统目录被误删后一直缺失） */
        String[] dirs = {
            "bin", "sbin", "lib", "lib64", "boot", "dev", "dev/pts", "dev/shm",
            "etc", "etc/apt", "etc/apt/sources.list.d", "etc/ssh", "etc/ssl", "etc/ssl/certs",
            "etc/nginx", "etc/cron.d", "etc/cron.daily", "etc/default", "etc/security", "etc/init.d",
            "home", "mnt", "media", "opt", "proc", "root", "run", "srv", "sys", "tmp",
            "usr", "usr/bin", "usr/sbin", "usr/lib", "usr/local", "usr/local/bin", "usr/share",
            "usr/share/man", "usr/share/man/man1", "usr/share/doc",
            "var", "var/log", "var/log/nginx", "var/lib", "var/lib/apt", "var/cache",
            "var/cache/apt", "var/spool", "var/spool/cron", "var/tmp", "var/run", "var/www", "var/www/html"
        };
        for (String d : dirs) mkSystem(comps("/" + d));
        /* /tmp 必须对所有人可写（真实 Linux 是 1777），否则普通用户无法写临时文件 */
        dao.update("UPDATE fsnode SET perms='777' WHERE user_id=0 AND name='tmp' AND parent_id=0", new Object[]{});

        /* ---------- /etc 系统配置文件 ---------- */
        file("/etc/os-release", "PRETTY_NAME=\"CloudOS 2.0 (Web Kernel)\"\nNAME=\"CloudOS\"\nVERSION_ID=\"2.0\"\nID=cloudos\nHOME_URL=\"https://clouddesk.local\"\n");
        file("/etc/issue", "CloudOS 2.0 \\n \\l\n");
        file("/etc/hosts", "127.0.0.1\tlocalhost\n127.0.1.1\tcloudos\n\n::1\tip6-localhost ip6-loopback\n");
        file("/etc/hostname", kv("hostname", "cloudos") + "\n");
        file("/etc/resolv.conf", "nameserver 127.0.0.53\noptions edns0 trust-ad\n");
        file("/etc/fstab", "# /etc/fstab: static file system information.\nUUID=cloudos-root  /       ext4  defaults  0 1\nUUID=cloudos-boot  /boot   ext4  defaults  0 2\ntmpfs              /tmp    tmpfs defaults  0 0\n");
        file("/etc/profile", "# /etc/profile: system-wide .profile file for the bourne shell\nif [ -d /etc/profile.d ]; then\n  for i in /etc/profile.d/*.sh; do\n    if [ -r $i ]; then . $i; fi\n  done\nfi\nexport PATH=$PATH\n");
        file("/etc/environment", "PATH=\"/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\"\n");
        file("/etc/sudoers", "# 本系统对登录用户启用免密 sudo（教学环境）\n# See sudoers(5) for details.\nDefaults        env_reset\nDefaults        secure_path=\"/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\"\nroot    ALL=(ALL:ALL) ALL\n%sudo   ALL=(ALL:ALL) NOPASSWD: ALL\n@includedir /etc/sudoers.d\n");
        file("/etc/shells", "/bin/sh\n/bin/bash\n/bin/dash\n/usr/bin/bash\n");
        file("/etc/nsswitch.conf", "passwd:         files\ngroup:          files\nshadow:         files\nhosts:          files dns\nnetworks:       files\n");
        file("/etc/timezone", kv("timezone", "Asia/Shanghai") + "\n");
        file("/etc/motd", "欢迎使用 CloudOS 2.0 (Web Kernel)\n输入 help 查看可用命令\n");
        file("/etc/crontab", "SHELL=/bin/sh\nPATH=/usr/local/sbin:/usr/local/bin:/sbin:/bin:/usr/sbin:/usr/bin\n# m h dom mon dow user  command\n17 *  * * *   root  cd / && run-parts --report /etc/cron.hourly\n");
        file("/etc/apt/sources.list", "deb https://mirror.clouddesk.local/cloudos 2.0 main\n");
        file("/etc/apt/apt.conf.d/99cloudos", "APT::Update::Post-Invoke-Success { \"touch /var/lib/apt/periodic/update-success-stamp\"; };\n");
        file("/etc/ssh/sshd_config", "Port 2222\nListenAddress 0.0.0.0\nPermitRootLogin no\nPasswordAuthentication yes\nX11Forwarding no\nSubsystem sftp internal-sftp\n");
        file("/etc/nginx/nginx.conf", "user www-data;\nworker_processes auto;\nhttp {\n    server {\n        listen 80;\n        root /var/www/html;\n    }\n}\n");
        file("/etc/init.d/README", "# 本系统使用 systemd 管理服务：systemctl start|stop|status|enable <服务>\n");
        file("/etc/security/limits.conf", "# <domain> <type> <item> <value>\n*  soft  nofile  1024\n*  hard  nofile  4096\n");
        file("/etc/default/grub", "GRUB_TIMEOUT=5\nGRUB_DEFAULT=0\n");
        file("/etc/ssl/certs/README", "# 教学环境不提供真实证书\n");
        file("/etc/ld.so.conf", "include /etc/ld.so.conf.d/*.conf\n");

        /* ---------- /proc 伪文件系统 ---------- */
        file("/proc/version", "Linux version 2.0-webkernel (root@cloudos) #1 SMP CloudOS web-kernel\n");
        file("/proc/uptime", "0.00 0.00\n");
        file("/proc/loadavg", "0.00 0.00 0.00 1/128 1\n");
        file("/proc/cpuinfo", "processor\t: 0\nvendor_id\t: GenuineCloud\nmodel name\t: CloudOS Virtual CPU @ 2.00GHz\ncpu MHz\t\t: 2000.000\ncache size\t: 8192 KB\n\nprocessor\t: 1\nvendor_id\t: GenuineCloud\nmodel name\t: CloudOS Virtual CPU @ 2.00GHz\ncpu MHz\t\t: 2000.000\ncache size\t: 8192 KB\n");
        file("/proc/meminfo", "MemTotal:       1019400 kB\nMemFree:         524288 kB\nMemAvailable:    786432 kB\nBuffers:          16384 kB\nCached:          180224 kB\nSwapTotal:       524284 kB\nSwapFree:        524284 kB\n");
        file("/proc/mounts", "/dev/sda1 /         ext4   rw,relatime 0 0\ntmpfs     /tmp      tmpfs  rw,nosuid,nodev 0 0\nproc      /proc     proc   rw,nosuid,nodev,noexec 0 0\n");
        file("/proc/filesystems", "\text4\n\tvfat\n\ttmpfs\n\tproc\n\tsysfs\n\tdevtmpfs\n");

        /* ---------- /dev 设备节点 ---------- */
        file("/dev/null", "");
        file("/dev/zero", "");
        file("/dev/random", "");
        file("/dev/tty", "");
        file("/dev/console", "");

        /* ---------- /usr/share 手册（whereis 会查 man1） ---------- */
        for (String m : new String[]{"ls","cat","grep","cp","mv","rm","mkdir","touch","chmod","chown","ps","kill","df","du","find","tar","ssh","apt","systemctl","crontab"}) {
            file("/usr/share/man/man1/" + m + ".1.gz", "CloudOS Manual — " + m + "(1)\n");
        }

        /* ---------- /var ---------- */
        file("/var/log/syslog", "");
        file("/var/log/auth.log", "");
        file("/var/log/dmesg", "");
        file("/var/log/cron.log", "");
        file("/var/log/nginx/access.log", "");
        file("/var/log/nginx/error.log", "");
        file("/var/www/html/index.html", "<!DOCTYPE html>\n<html><head><title>CloudOS</title></head><body><h1>It works!</h1></body></html>\n");
        file("/root/.bashrc", "# root 的 bash 配置\n");

        /* ---------- /usr/bin /bin /sbin 可执行文件 ---------- */
        for (String cmd : SYSTEM_BINS) {
            file("/usr/bin/" + cmd, "#!/bin/sh\n# " + cmd + " — CloudOS 内建命令（/usr/bin/" + cmd + "）\n", "755");
            file("/bin/" + cmd, "#!/bin/sh\n# " + cmd + "（/bin 软链接到 usr/bin 的命令入口）\n", "755");
        }
        for (String cmd : SYSTEM_SBINS) {
            file("/usr/sbin/" + cmd, "#!/bin/sh\n# " + cmd + " — 需要 root 权限的系统管理命令\n", "755");
            file("/sbin/" + cmd, "#!/bin/sh\n# " + cmd + "（/sbin 系统管理命令）\n", "755");
        }
    }

    /** /usr/bin 与 /bin 下的普通命令 */
    private static final String[] SYSTEM_BINS = {
        "ls", "cat", "grep", "cp", "mv", "rm", "mkdir", "rmdir", "touch", "ln", "chmod", "chown", "chgrp",
        "head", "tail", "wc", "sort", "uniq", "cut", "tr", "rev", "base64", "sha256sum", "echo", "printf",
        "date", "cal", "whoami", "id", "groups", "hostname", "uname", "arch", "uptime", "w", "who", "last",
        "ps", "top", "free", "df", "du", "find", "tree", "file", "stat", "which", "whereis", "whatis", "man",
        "less", "more", "tee", "seq", "expr", "bc", "sleep", "true", "false", "test", "env", "printenv",
        "base64", "tar", "zip", "unzip", "gzip", "gunzip", "curl", "wget", "ping", "ifconfig", "ip",
        "netstat", "ss", "neofetch", "clear", "reset", "bash", "sh", "dash", "python3", "python",
        "gcc", "g++", "javac", "java", "sqlite3", "nano", "vi", "vim", "history", "alias", "unalias",
        "export", "source", "cd", "pwd", "apt", "apt-get", "apt-cache", "dpkg", "crontab", "at", "journalctl",
        "dmesg", "lscpu", "lsblk", "mount", "umask", "basename", "dirname", "realpath", "mktemp", "tty",
        "locate", "updatedb", "service", "systemctl", "sudo", "su", "passwd", "kill", "killall", "nohup",
        "xargs", "sed", "awk", "diff", "patch", "md5sum", "sha1sum", "openssl", "ssh", "scp", "sftp"
    };

    /** /usr/sbin 与 /sbin 下的系统管理命令 */
    private static final String[] SYSTEM_SBINS = {
        "useradd", "userdel", "usermod", "groupadd", "groupdel", "groupmod", "chpasswd", "visudo",
        "iptables", "ufw", "nft", "sshd", "nginx", "apache2", "reboot", "shutdown", "poweroff", "halt",
        "init", "telinit", "fsck", "mkfs", "fdisk", "parted", "lsmod", "modprobe", "insmod", "rmmod",
        "ifup", "ifdown", "route", "ip6tables", "sysctl", "swapon", "swapoff", "mount.nfs", "blkid"
    };
    private static void mkSystem(List<String> cs) {
        long parent = 0;
        for (String c : cs) {
            List<Map<String, Object>> hit = dao.select(
                "SELECT id FROM fsnode WHERE user_id=0 AND parent_id=? AND name=? AND deleted='n'",
                new Object[]{ parent, c });
            if (!hit.isEmpty()) { parent = I(hit.get(0).get("id")); continue; }
            parent = dao.insert("INSERT INTO fsnode (user_id,parent_id,name,type,fsize,deleted,perms) VALUES (0,?,?,'d',4096,'n','755')",
                    new Object[]{ parent, c });
        }
    }

    private static void file(String abs, String content) { file(abs, content, "644"); }

    /** 幂等写入系统文件；perms 三位权限（644 / 755） */
    private static void file(String abs, String content, String perms) {
        List<String> cs = comps(abs);
        String name = cs.get(cs.size() - 1);
        long parent = walkSys(comps(parentOf(abs)));
        if (parent < 0) return;
        List<Map<String, Object>> hit = dao.select(
            "SELECT id FROM fsnode WHERE user_id=0 AND parent_id=? AND name=? AND deleted='n'", new Object[]{ parent, name });
        if (!hit.isEmpty()) return;
        dao.update("INSERT INTO fsnode (user_id,parent_id,name,type,content,fsize,deleted,perms) VALUES (0,?,?,'f',?,?,'n',?)",
                new Object[]{ parent, name, content, (long) content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length, perms });
    }

    private static long walkSys(List<String> cs) {
        long parent = 0;
        for (String c : cs) {
            List<Map<String, Object>> hit = dao.select(
                "SELECT id FROM fsnode WHERE user_id=0 AND parent_id=? AND name=? AND deleted='n'", new Object[]{ parent, c });
            if (hit.isEmpty()) return -1;
            parent = I(hit.get(0).get("id"));
        }
        return parent;
    }

    /* ================= 动态合成文件 ================= */

    static String kv(String k, String def) {
        List<Map<String, Object>> r = dao.select("SELECT v FROM kv WHERE k=?", new Object[]{ k });
        return r.isEmpty() ? def : P(r.get(0).get("v"));
    }
    static void kvSet(String k, String v) {
        dao.update("INSERT INTO kv (k,v) VALUES (?,?) ON DUPLICATE KEY UPDATE v=VALUES(v)", new Object[]{ k, v });
    }

    private static String synthContent(Session s, String abs) {
        if (abs.equals("/etc/passwd")) {
            StringBuilder b = new StringBuilder("root:x:0:0:root:/root:/bin/bash\n");
            List<Map<String, Object>> us = dao.select("SELECT id,username FROM user ORDER BY id", new Object[]{});
            for (Map<String, Object> u : us)
                b.append(P(u.get("username"))).append(":x:").append(1000 + I(u.get("id"))).append(":")
                 .append(1000 + I(u.get("id"))).append("::/home/").append(P(u.get("username"))).append(":/bin/bash\n");
            return b.toString();
        }
        if (abs.equals("/etc/group")) {
            StringBuilder b = new StringBuilder("root:x:0:\nsudo:x:27:\n");
            List<Map<String, Object>> us = dao.select("SELECT id,username FROM user ORDER BY id", new Object[]{});
            for (Map<String, Object> u : us)
                b.append(P(u.get("username"))).append(":x:").append(1000 + I(u.get("id"))).append(":\n");
            return b.toString();
        }
        if (abs.equals("/etc/shadow")) {
            StringBuilder b = new StringBuilder("root:!:19700:0:99999:7:::\n");
            List<Map<String, Object>> us = dao.select("SELECT id,username FROM user ORDER BY id", new Object[]{});
            for (Map<String, Object> u : us)
                b.append(P(u.get("username"))).append(":$6$clouddesk$:19700:0:99999:7:::\n");
            return b.toString();
        }
        if (abs.equals("/etc/hostname")) return kv("hostname", "cloudos") + "\n";
        if (abs.equals("/etc/timezone")) return kv("timezone", "Asia/Shanghai") + "\n";
        if (abs.equals("/etc/sudoers")) return "# 本系统对登录用户启用免密 sudo（教学环境）\n# See sudoers(5) for details.\nDefaults        env_reset\nDefaults        secure_path=\"/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin\"\nroot    ALL=(ALL:ALL) ALL\n%sudo   ALL=(ALL:ALL) NOPASSWD: ALL\n@includedir /etc/sudoers.d\n";
        if (abs.startsWith("/proc/")) {
            OperatingSystemMXBean os = (OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean();
            long total = 27800 * 1024 * 1024L;
            if (abs.equals("/proc/meminfo")) {
                long free = os.getFreeMemorySize(), avail = free, totalJ = os.getTotalMemorySize();
                if (totalJ > 0) total = totalJ;
                return String.format(
                    "MemTotal:       %8d kB%nMemFree:        %8d kB%nMemAvailable:   %8d kB%n" +
                    "Buffers:         %8d kB%nCached:          %8d kB%nSwapTotal:      %8d kB%nSwapFree:       %8d kB%n",
                    total / 1024, free / 1024, avail / 1024, 0L, 0L, 0L, 0L);
            }
            if (abs.equals("/proc/cpuinfo")) {
                int cores = os.getAvailableProcessors();
                StringBuilder b = new StringBuilder();
                for (int i = 0; i < cores; i++)
                    b.append("processor\t: ").append(i)
                     .append("\nvendor_id\t: AuthenticAMD\nmodel name\t: ").append(os.getName() == null ? "Ryzen 7 7840HS" : os.getName())
                     .append("\ncpu MHz\t\t: ").append(String.valueOf(os.getCpuLoad() >= 0 ? 3800 : 3800))
                     .append("\ncache size\t: 16384 KB\n\n");
                return b.toString();
            }
            if (abs.equals("/proc/version"))
                return "CloudOS web-kernel version 2.0 (servlet@tomcat) (javac 21) #1 SMP\n";
            if (abs.equals("/proc/uptime"))
                return (System.currentTimeMillis() - bootEpoch()) / 1000 + " 0.00\n";
            if (abs.equals("/proc/loadavg")) {
                double a = os.getSystemLoadAverage();
                return String.format("%.2f 0.10 0.05 1/%d 12345\n", a <= 0 ? 0.05 : a, os.getAvailableProcessors());
            }
        }
        return null;
    }

    static long bootEpoch() {
        long t = 0;
        List<Map<String, Object>> r = dao.select("SELECT v FROM kv WHERE k='boot_epoch'", new Object[]{});
        if (!r.isEmpty()) { try { t = Long.parseLong(P(r.get(0).get("v"))); } catch (Exception e) { t = 0; } }
        if (t == 0) { t = System.currentTimeMillis(); kvSet("boot_epoch", String.valueOf(t)); }
        return t;
    }

    /* ================= 日志 ================= */

    public static void log(String facility, String unit, String msg) {
        log(facility, unit, msg, null);
    }

    /** 写系统日志；userId 非空时记录到操作的账号，供 last/who 等命令使用 */
    public static void log(String facility, String unit, String msg, Integer userId) {
        dao.update("INSERT INTO syslog (user_id,facility,level,unit,msg) VALUES (?,?,'info',?,?)",
                new Object[]{ userId, facility, unit, msg });
    }

    /* ================= 系统信息 ================= */

    public static String ipInfo() {
        StringBuilder b = new StringBuilder();
        try {
            Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
            int idx = 1;
            while (nis.hasMoreElements()) {
                NetworkInterface ni = nis.nextElement();
                if (ni.isLoopback() || !ni.isUp()) continue;
                Enumeration<InetAddress> addrs = ni.getInetAddresses();
                while (addrs.hasMoreElements()) {
                    InetAddress a = addrs.nextElement();
                    if (a.getHostAddress().contains(":")) continue;
                    b.append(idx).append(": ").append(ni.getName()).append(": <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc fq_codel state UP group default qlen 1000\n")
                     .append("    inet ").append(a.getHostAddress()).append("/24 brd ").append(a.getHostAddress().replaceFirst("\\.\\d+$", ".255"))
                     .append(" scope global ").append(ni.getName()).append("\n");
                    idx++;
                }
            }
            NetworkInterface lo = NetworkInterface.getByName("lo");
            if (lo != null) {
                b.insert(0, "1: lo: <LOOPBACK,UP,LOWER_UP> mtu 65536 qdisc noqueue state UNKNOWN group default qlen 1000\n    inet 127.0.0.1/8 scope host lo\n");
            }
        } catch (Exception e) { /* 网卡枚举失败时返回已拼接内容 */ }
        if (b.indexOf("10.") < 0 && b.indexOf("192.168.") < 0) {
            b.append("2: eth0: <BROADCAST,MULTICAST,UP,LOWER_UP> mtu 1500 qdisc fq_codel state UP group default qlen 1000\n")
             .append("    inet 172.17.0.2/16 brd 172.17.255.255 scope global eth0\n");
        }
        return b.toString();
    }

    public static byte[] readUrl(String url, int timeoutMs, StringBuilder finalUrl) throws IOException {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(timeoutMs); c.setReadTimeout(timeoutMs);
        c.setInstanceFollowRedirects(false);
        int code = c.getResponseCode();
        if ((code == 301 || code == 302 || code == 303 || code == 307 || code == 308) && finalUrl != null) {
            String loc = c.getHeaderField("Location");
            if (loc != null) {
                finalUrl.append(loc);
                return readUrl(loc, timeoutMs, finalUrl);
            }
        }
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[8192]; int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
        }
        return bo.toByteArray();
    }

    public static String now() {
        return new Timestamp(System.currentTimeMillis()).toString();
    }
}
