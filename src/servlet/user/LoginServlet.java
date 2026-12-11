package servlet.user;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import dto.UserDTO;
import service.UserService;
import util.JsonUtil;

/**
 * 登录：POST /user_login  参数 username, password
 * 成功后 Session 里写入 userId / username，并初始化用户默认文件。
 */
@WebServlet("/user_login")
public class LoginServlet extends HttpServlet {

    private final service.UserService service = new service.UserService();

    /** 登录失败计数：key = 用户名，值为失败次数（内存态，进程重启即清空） */
    private static final java.util.concurrent.ConcurrentHashMap<String, int[]> FAILS =
            new java.util.concurrent.ConcurrentHashMap<String, int[]>();
    /** 达到该失败次数后开始指数退避 */
    private static final int THRESHOLD = 3;
    /** 退避上限（毫秒） */
    private static final long MAX_BACKOFF = 5000L;

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");

        String username = request.getParameter("username");
        String password = request.getParameter("password");
        String user = username == null ? "" : username.trim();

        /* 退避只针对"连续输错"，密码正确时立即放行并清零，避免误伤正常使用 */
        UserDTO u = service.login(username, password);
        if (u == null) {
            FAILS.compute(user, (k, v) -> new int[]{ (v == null ? 0 : v[0]) + 1 });
            int[] now = FAILS.get(user);
            int f = now == null ? 1 : now[0];
            /* 连续失败后按指数退避拖慢请求，抬高撞库成本（正确密码不受影响） */
            if (f >= THRESHOLD) {
                long wait = Math.min(MAX_BACKOFF, 500L * (1L << Math.min(f - THRESHOLD, 4)));
                try { Thread.sleep(wait); } catch (InterruptedException ignore) { }
            }
            String msg = "用户名或密码错误";
            if (f >= THRESHOLD) {
                msg = "用户名或密码错误（已连续失败 " + f + " 次，请稍后再试）";
            }
            /* 不区分"用户不存在"与"密码错误"，避免用户名枚举 */
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", msg));
            return;
        }
        FAILS.remove(user);
        /* 防会话固定：登录成功前先换一个新的 session id */
        request.getSession().invalidate();
        HttpSession session = request.getSession(true);
        session.setAttribute("userId", u.getId());
        session.setAttribute("username", u.getUsername());

        // 首次登录初始化桌面文件
        new service.FsService().initHome(u.getId());
        /* 记录登录事件：last / lastlog 只显示这类记录 */
        try { shell.Core.log("auth", "login", "登录成功", u.getId()); } catch (Exception ignore) { }

        response.getWriter().write(JsonUtil.obj(
                "ok", true,
                "userId", u.getId(),
                "username", u.getUsername(),
                "quota", u.getQuota(),
                "used", u.getUsed(),
                "wallpaper", u.getWallpaper(),
                "accent", u.getAccent()));
    }
}
