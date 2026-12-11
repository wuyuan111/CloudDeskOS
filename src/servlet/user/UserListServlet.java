package servlet.user;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import dao.BaseDao;
import util.JsonUtil;

/**
 * 登录页用户列表：GET /user_list
 * 与真实 GDM 一致，把所有账号平铺在登录界面（只返回用户名，不含密码）。
 */
@WebServlet("/user_list")
public class UserListServlet extends HttpServlet {

    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        response.setContentType("application/json;charset=UTF-8");
        List<Map<String, Object>> rows = new BaseDao().select(
                "SELECT username FROM user ORDER BY id", new Object[]{});
        List<String> users = new ArrayList<String>();
        for (Map<String, Object> r : rows) users.add(String.valueOf(r.get("username")));
        response.getWriter().write(JsonUtil.obj("ok", true, "users", users));
    }
}
