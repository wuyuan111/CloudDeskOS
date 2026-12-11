package servlet.fs;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import dao.BaseDao;
import shell.CmdBasic;
import shell.CmdDev;
import shell.Core;
import shell.Engine;
import shell.Parser;
import util.JsonUtil;

/**
 * 网页终端的后端执行入口：POST /term_exec
 *   cmd=命令          执行命令，返回 {out, code, cwd, user}
 *   pw=密码           处理 sudo/su/passwd 的密码输入
 *   complete=1&line=  Tab 补全
 */
@WebServlet("/term_exec")
public class TermExecServlet extends HttpServlet {

    private final BaseDao dao = new BaseDao();

    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        req.setCharacterEncoding("UTF-8");
        resp.setContentType("application/json;charset=UTF-8");

        HttpSession hs = req.getSession();
        Integer userId = (Integer) hs.getAttribute("userId");
        if (userId == null) { resp.getWriter().write(JsonUtil.obj("ok", false, "msg", "未登录")); return; }

        /* 关机/重启是进程级全局事件：必须在鉴权之后判定，否则未登录请求也能把它消费掉 */
        int powerEvent = Core.consumeShutdown();
        if (powerEvent != 0) {
            boolean reboot = powerEvent == 2;
            if (reboot) hs.removeAttribute("shellSession");
            else hs.invalidate();
            resp.getWriter().write(JsonUtil.obj("ok", true, "out",
                    reboot ? "系统即将重启…\n" : "系统即将关机，返回虚拟机列表。\n",
                    "code", 0, "poweroff", true, "reboot", reboot));
            return;
        }

        /* 不信任 Host 头（可被伪造），固定用本机回环地址做引擎内部调用 */
        String port = String.valueOf(req.getLocalPort());
        CmdDev.BASE_URL = "http://127.0.0.1:" + port + req.getContextPath();

        Core.Session s = (Core.Session) hs.getAttribute("shellSession");
        if (s == null) {
            s = new Core.Session();
            s.uid = userId;
            s.user = usernameOf(userId);
            s.cwd = Core.comps("/home/" + s.user);
            s.env.put("PATH", "/usr/local/bin:/usr/bin:/bin:/usr/sbin:/sbin");
            Core.initSystemTree();
            hs.setAttribute("shellSession", s);
        }

        Engine eng = new Engine();
        String cmd = req.getParameter("cmd");
        String pw = req.getParameter("pw");
        String complete = req.getParameter("complete");

        // ---- Tab 补全 ----
        if (complete != null) {
            List<String> cands = complete(s, complete);
            String replaced = complete;
            resp.getWriter().write(JsonUtil.obj("ok", true, "cands", cands, "line", complete));
            return;
        }

        // ---- su / passwd 的密码输入 ----
        if (pw != null && s.pendingAuth != null) {
            String result = CmdBasic.handlePending(s, pw, eng);
            if (result == null) result = "";
            boolean more = s.pendingAuth != null;
            resp.getWriter().write(JsonUtil.obj("ok", true, "out", result,
                    "needPw", more, "prompt", more ? "再输入一次密码: " : "",
                    "code", 0, "cwd", Parser.absOf(s), "user", s.user));
            return;
        }

        // ---- 取消卡住的 heredoc（终端 Ctrl+C） ----
        if ("1".equals(req.getParameter("cancel"))) {
            hs.setAttribute("heredocTarget", null);
            hs.setAttribute("heredocDelim", null);
            hs.setAttribute("heredocBuf", null);
            resp.getWriter().write(JsonUtil.obj("ok", true, "out", "", "code", 0,
                    "cwd", Parser.absOf(s), "user", s.user));
            return;
        }

        // ---- heredoc：cat > 文件 << EOF ----
        String hdState = (String) hs.getAttribute("heredocTarget");
        if (hdState != null) {
            String delim = (String) hs.getAttribute("heredocDelim");
            StringBuilder buf = new StringBuilder((String) hs.getAttribute("heredocBuf"));
            if (cmd.trim().equals(delim)) {
                boolean app = "1".equals(String.valueOf(hs.getAttribute("heredocAppend")));
                String err;
                if (app && Core.node(s, Core.abs(s, hdState)) != null)
                    err = Core.append(s, Core.abs(s, hdState), buf.toString());
                else
                    err = Core.write(s, Core.abs(s, hdState), buf.toString());
                hs.setAttribute("heredocTarget", null);
                hs.setAttribute("heredocAppend", null);
                String out = (err == null ? "已写入 " + hdState : err) + "\n";
                resp.getWriter().write(JsonUtil.obj("ok", true, "out", out, "code", err == null ? 0 : 1,
                        "cwd", Parser.absOf(s), "user", s.user));
                return;
            }
            buf.append(cmd).append('\n');
            hs.setAttribute("heredocBuf", buf.toString());
            resp.getWriter().write(JsonUtil.obj("ok", true, "out", "", "code", 0,
                    "heredoc", true, "cwd", Parser.absOf(s), "user", s.user));
            return;
        }
        java.util.regex.Matcher hd = java.util.regex.Pattern
                .compile("^(.*?)<<\\s*['\"]?(\\w+)['\"]?\\s*$").matcher(cmd == null ? "" : cmd);
        if (hd.find()) {
            String left = hd.group(1).trim();
            java.util.regex.Matcher tgt = java.util.regex.Pattern.compile("(>>?)\\s*(\\S+)").matcher(left);
            if (tgt.find()) {
                hs.setAttribute("heredocTarget", tgt.group(2));
                hs.setAttribute("heredocAppend", ">>".equals(tgt.group(1)) ? "1" : null);
                hs.setAttribute("heredocDelim", hd.group(2));
                hs.setAttribute("heredocBuf", "");
                resp.getWriter().write(JsonUtil.obj("ok", true, "out",
                        "heredoc 模式：逐行输入内容，最后输入 " + hd.group(2) + " 结束\n", "code", 0,
                        "heredoc", true, "cwd", Parser.absOf(s), "user", s.user));
                return;
            }
        }

        // ---- 执行 ----
        if (cmd != null && !cmd.trim().isEmpty()) s.history.add(cmd.trim());
        String outText;
        int code;
        try {
            outText = eng.runLine(s, cmd == null ? "" : cmd.trim());
            code = s.lastStatus;
        } catch (Exception e) {
            code = 1;
            outText = "执行出错: " + e.getMessage() + "\n";
        }
        boolean poweringOff = s.extra.containsKey("shutdown") || s.extra.containsKey("reboot");
        boolean rebooting = s.extra.containsKey("reboot");
        if (poweringOff) {
            if (rebooting) req.getSession().removeAttribute("shellSession");
            else req.getSession().invalidate();
            resp.getWriter().write(JsonUtil.obj("ok", true, "out", outText, "code", code,
                    "poweroff", true, "reboot", rebooting,
                    "cwd", Parser.absOf(s), "user", s.user));
            return;
        }
        boolean exitFlag = s.extra.containsKey("exit");
        /* 退出标志只生效一次：清掉标记并销毁会话，否则之后每条命令都返回 exit，网页终端会卡住 */
        if (exitFlag) { s.extra.remove("exit"); hs.removeAttribute("shellSession"); }
        /* clear：后端只置标记，实际清屏由网页终端执行 */
        boolean clearFlag = s.extra.containsKey("clear");
        if (clearFlag) s.extra.remove("clear");
        if (s.pendingAuth != null) {
            resp.getWriter().write(JsonUtil.obj("ok", true, "out", outText,
                    "needPw", true, "prompt", "", "code", 1001,
                    "cwd", Parser.absOf(s), "user", s.user));
            return;
        }
        resp.getWriter().write(JsonUtil.obj("ok", true, "out", outText, "code", code,
                exitFlag ? "exit" : "cwd", exitFlag ? Boolean.TRUE : Parser.absOf(s),
                "clear", clearFlag,
                "user", s.user));
    }

    private String usernameOf(int uid) {
        List<Map<String, Object>> r = dao.select("SELECT username FROM user WHERE id=?", new Object[]{ uid });
        return r.isEmpty() ? "user" : String.valueOf(r.get(0).get("username"));
    }

    /** Tab 补全：第一个词补命令名，其余补当前目录文件名 */
    private List<String> complete(Core.Session s, String line) {
        List<String> cands = new ArrayList<String>();
        String word = line;
        boolean first = !line.contains(" ");
        int sp = line.lastIndexOf(' ');
        if (sp >= 0) word = line.substring(sp + 1);
        else word = line;
        if (first && !word.contains("/")) {
            Engine eng = new Engine();
            for (String n : eng.allCmdNames()) if (n.startsWith(word)) cands.add(n);
            return cands;
        }
        int slash = word.lastIndexOf('/');
        String dirPart = slash >= 0 ? word.substring(0, slash + 1) : "";
        String prefix = slash >= 0 ? word.substring(slash + 1) : word;
        String dirAbs = dirPart.isEmpty() ? Parser.absOf(s) : Core.abs(s, dirPart);
        for (Map<String, Object> k : Core.kids(s, dirAbs)) {
            String name = String.valueOf(k.get("name"));
            if (name.startsWith(prefix)) cands.add(dirPart + name + ("d".equals(String.valueOf(k.get("type"))) ? "/" : ""));
        }
        return cands;
    }
}
