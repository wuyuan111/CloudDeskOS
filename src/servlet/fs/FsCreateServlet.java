package servlet.fs;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import service.FsService;
import util.JsonUtil;

/**
 * 新建目录/文本文件：POST /fs_create  参数 parentId, name, type(d/f), content
 */
@WebServlet("/fs_create")
public class FsCreateServlet extends HttpServlet {

    private final FsService service = new FsService();

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        int userId = (Integer) request.getSession().getAttribute("userId");

        int parentId;
        String name = request.getParameter("name");
        String type = request.getParameter("type");
        String content = request.getParameter("content");
        try { parentId = Integer.parseInt(request.getParameter("parentId")); }
        catch (Exception ex) {
            response.setStatus(400);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "参数错误"));
            return;
        }
        if (!"d".equals(type) && !"f".equals(type)) {
            response.setStatus(400);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "类型只能是 d 或 f"));
            return;
        }
        if (name == null || name.trim().isEmpty() || name.length() > 200) {
            response.setStatus(400);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "名称不能为空且不超过200字"));
            return;
        }

        String err = service.create(userId, parentId, name, type, content);
        response.getWriter().write(JsonUtil.obj("ok", err == null,
                "msg", err == null ? "创建成功" : err));
    }
}
