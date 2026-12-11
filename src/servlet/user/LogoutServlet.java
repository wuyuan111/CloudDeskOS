package servlet.user;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

/**
 * 退出登录：GET /user_logout
 */
@WebServlet("/user_logout")
public class LogoutServlet extends HttpServlet {

    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.getSession().invalidate();
        /* ajax=1：只注销并返回 JSON，不重定向。
           用普通 fetch 调用 user_logout 时，302 重定向会被 fetch 跟随，
           导致浏览器提前导航，抢在调用方的 location.href 之前跳走
           （表现为"重启"退化成"关机"，回到虚拟机列表）。 */
        if ("1".equals(request.getParameter("ajax"))) {
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write("{\"ok\":true}");
            return;
        }
        response.sendRedirect("index.jsp?login=1");
    }
}
