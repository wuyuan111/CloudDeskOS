package servlet.fs;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import service.FsService;
import util.JsonUtil;

/**
 * 文件列表：GET /fs/list?parentId=0  与  GET /fs/trash
 */
@WebServlet("/fs_list")
public class FsListServlet extends HttpServlet {

    private final FsService service = new FsService();

    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        response.setContentType("application/json;charset=UTF-8");
        HttpSession session = request.getSession();
        int userId = (Integer) session.getAttribute("userId");

        List<Map<String, Object>> list;
        if ("trash".equals(request.getParameter("mode"))) {
            list = service.trash(userId);
        } else {
            int parentId;
            try { parentId = Integer.parseInt(request.getParameter("parentId")); }
            catch (Exception ex) {
                response.setStatus(400);
                response.getWriter().write(JsonUtil.obj("ok", false, "msg", "参数错误"));
                return;
            }
            list = service.list(userId, parentId);
        }
        response.getWriter().write(JsonUtil.obj("ok", true, "list", list));
    }
}
