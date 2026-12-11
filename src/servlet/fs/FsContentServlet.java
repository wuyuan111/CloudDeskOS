package servlet.fs;

import java.io.IOException;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import dto.FsNodeDTO;
import service.FsService;
import util.JsonUtil;

/**
 * 文件内容读写：
 * GET  /fs_content?id=1            读取文本文件内容
 * POST /fs_content?id=1&content=.. 保存文本文件内容
 */
@WebServlet("/fs_content")
public class FsContentServlet extends HttpServlet {

    private final FsService service = new FsService();

    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        response.setContentType("application/json;charset=UTF-8");
        int userId = (Integer) request.getSession().getAttribute("userId");
        int id;
        try { id = Integer.parseInt(request.getParameter("id")); }
        catch (Exception ex) {
            response.setStatus(400);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "参数错误"));
            return;
        }
        FsNodeDTO n = service.get(userId, id);
        if (n == null || !"f".equals(n.getType())) {
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "文件不存在"));
            return;
        }
        /* 上传的二进制/文本文件：磁盘内容直接读取（小文本可进记事本编辑） */
        if (n.getPath() != null && !n.getPath().isEmpty()) {
            java.io.File f = util.UploadPath.resolve(getServletContext(), n.getPath());
            if (!f.exists()) {
                response.getWriter().write(JsonUtil.obj("ok", false, "msg", "磁盘文件已丢失"));
                return;
            }
            if (f.length() > 2 * 1024 * 1024) {
                response.getWriter().write(JsonUtil.obj("ok", false, "msg", "文件过大，请在播放器/下载中使用"));
                return;
            }
            byte[] data = java.nio.file.Files.readAllBytes(f.toPath());
            for (int i = 0; i < Math.min(data.length, 4096); i++) {
                if (data[i] == 0) {
                    response.getWriter().write(JsonUtil.obj("ok", false, "msg", "二进制文件，不能用记事本打开"));
                    return;
                }
            }
            response.getWriter().write(JsonUtil.obj("ok", true,
                    "name", n.getName(),
                    "content", new String(data, "UTF-8")));
            return;
        }
        response.getWriter().write(JsonUtil.obj("ok", true,
                "name", n.getName(),
                "content", n.getContent() == null ? "" : n.getContent()));
    }

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        int userId = (Integer) request.getSession().getAttribute("userId");
        int id;
        try { id = Integer.parseInt(request.getParameter("id")); }
        catch (Exception ex) {
            response.setStatus(400);
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "参数错误"));
            return;
        }
        String content = request.getParameter("content");

        String err = service.saveContent(userId, id, content);
        response.getWriter().write(JsonUtil.obj("ok", err == null,
                "msg", err == null ? "保存成功" : err));
    }
}
