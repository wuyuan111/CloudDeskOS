package servlet.fs;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

import javax.servlet.ServletException;
import javax.servlet.annotation.MultipartConfig;
import javax.servlet.annotation.WebServlet;
import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import javax.servlet.http.Part;

import dao.FsNodeDao;
import dao.UserDao;
import service.FsService;
import util.JsonUtil;

/**
 * 上传：POST /fs_upload (multipart/form-data)  参数 parentId, file
 * 二进制文件保存到 WEB-INF/uploads/<userId>/，元数据入库。
 */
@WebServlet("/fs_upload")
@MultipartConfig(maxFileSize = 200L * 1024 * 1024, maxRequestSize = 220L * 1024 * 1024)   // 单文件上限 200MB（支持视频）
public class FsUploadServlet extends HttpServlet {

    private final FsService service = new FsService();

    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {
        request.setCharacterEncoding("UTF-8");
        response.setContentType("application/json;charset=UTF-8");
        int userId = (Integer) request.getSession().getAttribute("userId");

        int parentId;
        try { parentId = Integer.parseInt(request.getParameter("parentId")); }
        catch (Exception ex) {
            response.setStatus(400);
            response.getWriter().write(util.JsonUtil.obj("ok", false, "msg", "参数错误"));
            return;
        }
        Part part = request.getPart("file");
        if (part == null || part.getSubmittedFileName() == null
                || part.getSubmittedFileName().isEmpty()) {
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "未收到文件"));
            return;
        }
        String original = part.getSubmittedFileName();

        /* 校验父目录：不存在/不是目录就拒绝，避免文件成为孤岛 */
        if (parentId != 0) {
            dto.FsNodeDTO parent = service.findById(userId, parentId);
            if (parent == null || !"d".equals(parent.getType())) {
                response.getWriter().write(JsonUtil.obj("ok", false, "msg", "目标目录不存在"));
                return;
            }
        }
        // 磁盘配额检查
        if (!service.checkQuota(userId, part.getSize())) {
            response.getWriter().write(JsonUtil.obj("ok", false, "msg", "磁盘配额不足"));
            return;
        }
        // 落盘：WEB-INF/uploads/<userId>/时间戳_文件名
        File dir = new File(getServletContext().getRealPath("/WEB-INF/uploads/" + userId));
        if (!dir.exists()) dir.mkdirs();
        /* 单一可信名：磁盘与数据库都用净化后的名字，避免入库名与磁盘名不一致 */
        String safeName = original.replaceAll("[\\\\/:*?\"<>|]", "_").trim();
        if (safeName.length() > 100) {
            int dot = safeName.lastIndexOf('.');
            String ext = dot > 0 ? safeName.substring(dot) : "";
            safeName = safeName.substring(0, 100 - ext.length()) + ext;
        }
        if (safeName.isEmpty() || safeName.equals(".") || safeName.equals("..")) safeName = "upload";
        /* 同名文件自动加 (2)(3)… 后缀，避免界面上出现两个一模一样的名字 */
        FsNodeDao daoForName = new FsNodeDao();
        String finalName = safeName;
        if (daoForName.nameExists(userId, parentId, finalName)) {
            String base = finalName;
            String ext = "";
            int dot = finalName.lastIndexOf('.');
            if (dot > 0) { base = finalName.substring(0, dot); ext = finalName.substring(dot); }
            int seq = 2;
            while (daoForName.nameExists(userId, parentId, base + " (" + seq + ")" + ext)) seq++;
            finalName = base + " (" + seq + ")" + ext;
        }
        File target = new File(dir, System.currentTimeMillis() + "_" + finalName);
        try (InputStream in = part.getInputStream();
             FileOutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) > 0) out.write(buf, 0, len);
        }

        /* 只存相对路径（uploads/<uid>/<file>），下载/删除时再用 getRealPath 动态解析。
           存绝对路径会导致部署目录变化后全部失效，也会让源码目录与部署目录各留一份。 */
        String relPath = "uploads/" + userId + "/" + target.getName();
        int id = new FsNodeDao().addBinFile(userId, parentId, finalName,
                relPath, target.length());
        new UserDao().addUsed(userId, target.length());
        response.getWriter().write(JsonUtil.obj("ok", true, "id", id, "msg", "上传成功"));
    }
}
