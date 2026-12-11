package servlet.user;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import dao.UserDao;
import service.UserService;
import util.JsonUtil;
import util.MD5Util;

/**
 * 忘记密码（演示版）：POST /user_reset  参数 username, newpwd
 * 校验用户名存在后直接重置为新密码。
 * 正式生产环境应改为邮箱/手机验证码流程。
 */
@WebServlet("/user_reset")
public class UserResetServlet extends HttpServlet {

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");

        String username = request.getParameter("username");
        String oldpwd = request.getParameter("oldpwd");
        String newpwd = request.getParameter("newpwd");

        if (newpwd == null || newpwd.length() < 3) {
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "新密码不足3位"));
            return;
        }
        UserDao dao = new UserDao();
        if (username == null || dao.findByUsername(username.trim()) == null) {
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "该用户名不存在"));
            return;
        }
        if (oldpwd == null || new UserService().login(username.trim(), oldpwd) == null) {
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "原密码错误"));
            return;
        }
        dao.updatePassword(dao.findByUsername(username.trim()).getId(), MD5Util.encode(newpwd));
        response.getWriter().write(JsonUtil.obj("ok", true, "msg", "密码已重置，请用新密码登录"));
    }
}
