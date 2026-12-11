package servlet.fs;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

import service.FsService;
import util.JsonUtil;

/**
 * 文件节点操作：POST /fs_node
 * action=rename 参数 id,name
 * action=trash   参数 id     移入回收站
 * action=restore 参数 id     从回收站还原
 * action=delete  参数 id     彻底删除（释放配额）
 * action=move    参数 id,parentId
 * action=copy    参数 id,parentId[,name]
 */
@WebServlet("/fs_node")
public class FsNodeServlet extends HttpServlet {

    private final FsService service = new FsService();

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        Object uidObj = request.getSession().getAttribute("userId");
        if (!(uidObj instanceof Integer)) {
            response.setStatus(401);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "未登录"));
            return;
        }
        int userId = (Integer) uidObj;

        int id;
        try {
            id = Integer.parseInt(request.getParameter("id"));
        } catch (Exception ex) {
            response.setStatus(400);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "参数错误"));
            return;
        }
        if (id <= 0) {
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "无效的节点"));
            return;
        }

        String action = request.getParameter("action");
        String msg;
        try {
            switch (action == null ? "" : action) {
                case "rename":
                    msg = service.rename(userId, id, request.getParameter("name"));
                    break;
                case "trash":
                    service.trash(userId, id);
                    msg = null;
                    break;
                case "restore":
                    msg = service.restore(userId, id);
                    break;
                case "delete": {
                    long freed = service.destroy(userId, id);
                    new dao.UserDao().addUsed(userId, -freed);
                    msg = null;
                    break;
                }
                case "move":
                    msg = service.move(userId, id, Integer.parseInt(request.getParameter("parentId")));
                    break;
                case "copy":
                    msg = service.copy(userId, id, Integer.parseInt(request.getParameter("parentId")),
                            request.getParameter("name"));
                    break;
                default:
                    msg = "未知操作";
            }
        } catch (NumberFormatException ex) {
            response.setStatus(400);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "参数错误"));
            return;
        }
        response.getWriter().write(JsonUtil.obj("ok", msg == null, "msg", msg));
    }
}
