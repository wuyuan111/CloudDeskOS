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
 * 用户信息与设置：POST /user_setting
 * action=info    查询当前用户信息
 * action=save    保存壁纸/主题色  参数 wallpaper, accent
 * action=pwd     修改密码          参数 oldpwd, newpwd
 */
@WebServlet("/user_setting")
public class UserSettingServlet extends HttpServlet {

    private final UserService service = new UserService();

    /** 桌面启动时的信息查询是 GET，与 POST 同处理 */
    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        doPost(request, response);
    }

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");

        HttpSession session = request.getSession();
        int userId = (Integer) session.getAttribute("userId");
        String action = request.getParameter("action");

        if ("info".equals(action)) {
            UserDTO u = service.findById(userId);
            response.getWriter().write(JsonUtil.obj(
                    "ok", true,
                    "username", u.getUsername(),
                    "quota", u.getQuota(),
                    "used", u.getUsed(),
                    "wallpaper", u.getWallpaper(),
                    "accent", u.getAccent()));
            return;
        }
        if ("save".equals(action)) {
            int wallpaper;
            try { wallpaper = Integer.parseInt(request.getParameter("wallpaper")); }
            catch (Exception ex) {
                response.setStatus(400);
                response.getWriter().write(JsonUtil.obj("ok", false, "msg", "参数错误"));
                return;
            }
            String accent = request.getParameter("accent");
            service.saveSettings(userId, wallpaper, accent);
            response.getWriter().write(JsonUtil.obj("ok", true, "msg", "设置已保存到服务器"));
            return;
        }
        if ("pwd".equals(action)) {
            boolean ok = service.changePassword(userId,
                    request.getParameter("oldpwd"), request.getParameter("newpwd"));
            response.getWriter().write(JsonUtil.obj("ok", ok,
                    "msg", ok ? "密码修改成功" : "旧密码错误或新密码不足3位"));
            return;
        }
        response.getWriter().write(JsonUtil.obj("ok", false, "msg", "未知操作"));
    }
}
