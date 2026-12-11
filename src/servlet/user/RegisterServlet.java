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
 * 注册：POST /user_register  参数 username, password
 */
@WebServlet("/user_register")
public class RegisterServlet extends HttpServlet {

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");

        String username = request.getParameter("username");
        String password = request.getParameter("password");

        int r = new UserService().register(username, password);
        String msg;
        switch (r) {
            case -1: msg = "用户名为空或密码不足3位"; break;
            case -2: msg = "用户名已存在"; break;
            default: msg = "注册成功，请登录";
        }
        response.getWriter().write(JsonUtil.obj("ok", r > 0, "msg", msg));
    }
}
