package servlet.fs;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.net.URLEncoder;

import javax.servlet.ServletException;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.HttpSession;

import dto.FsNodeDTO;
import service.FsService;

/**
 * 下载：GET /fs_download?id=1
 * 文本文件直接输出内容；二进制文件按磁盘路径流式输出。
 */
@WebServlet("/fs_download")
public class FsDownloadServlet extends HttpServlet {

    private final FsService service = new FsService();

    protected void doGet(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        int userId = (Integer) request.getSession().getAttribute("userId");
        int id;
        try { id = Integer.parseInt(request.getParameter("id")); }
        catch (Exception ex) {
            response.setStatus(400);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(util.JsonUtil.obj("ok", false, "msg", "参数错误"));
            return;
        }
        FsNodeDTO n = service.get(userId, id);
        if (n == null || !"f".equals(n.getType())) {
            response.sendError(404);
            return;
        }

        String filename = URLEncoder.encode(n.getName(), "UTF-8").replace("+", "%20");
        response.setHeader("Content-Disposition", "attachment; filename*=UTF-8''" + filename);
        response.setContentType("application/octet-stream");

        OutputStream out = response.getOutputStream();
        if (n.getPath() != null && !n.getPath().isEmpty()) {
            // 二进制文件：从磁盘流式输出；支持 HTTP Range（浏览器拖动音频/视频进度条必需）
            /* 路径用 UploadPath 统一解析：库里存相对路径，运行时解析到当前应用目录 */
            File f = util.UploadPath.resolve(getServletContext(), n.getPath());
            /* 物理文件可能已被清理/丢失：返回 404 而不是 500 */
            if (f == null || !f.isFile()) {
                response.sendError(404);
                return;
            }
            long total = f.length();
            String range = request.getHeader("Range");
            if (range != null && range.matches("bytes=\\d*-\\d*")) {
                long from = 0, to = total - 1;
                String[] parts = range.substring(6).split("-");
                if (!parts[0].isEmpty()) from = Long.parseLong(parts[0]);
                if (parts.length > 1 && !parts[1].isEmpty()) to = Long.parseLong(parts[1]);
                if (from > to || from >= total) {
                    response.setStatus(416);
                    response.setHeader("Content-Range", "bytes */" + total);
                    return;
                }
                if (to >= total) to = total - 1;
                response.setStatus(206);
                response.setHeader("Content-Range", "bytes " + from + "-" + to + "/" + total);
                response.setContentType("application/octet-stream");
                response.setContentLengthLong(to - from + 1);
                try (FileInputStream in = new FileInputStream(f)) {
                    in.skip(from);
                    byte[] buf = new byte[8192];
                    long remain = to - from + 1;
                    int len;
                    while (remain > 0 && (len = in.read(buf, 0, (int) Math.min(buf.length, remain))) > 0) {
                        out.write(buf, 0, len);
                        remain -= len;
                    }
                }
                return;
            }
            response.setContentLengthLong(total);
            try (FileInputStream in = new FileInputStream(f)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
            }
        } else {
            // 文本文件：内容在数据库里
            byte[] data = (n.getContent() == null ? "" : n.getContent()).getBytes("UTF-8");
            response.setContentLengthLong(data.length);
            out.write(data);
        }
        out.flush();
    }
}
