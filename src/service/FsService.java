package service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import dao.FsNodeDao;
import dao.UserDao;
import dto.FsNodeDTO;

/**
 * 虚拟文件系统业务层：目录操作、回收站、配额控制。
 */
public class FsService {

    /** ServletContext 引用：用于把库里的相对上传路径解析成实际磁盘路径 */
    private static javax.servlet.ServletContext CTX;
    public static void setServletContext(javax.servlet.ServletContext ctx) { CTX = ctx; }

    private final FsNodeDao dao = new FsNodeDao();
    private final UserDao userDao = new UserDao();

    /** 登录时初始化/补齐标准目录（幂等：已存在的跳过，兼容老账号） */
    public void initHome(int userId) {
        List<Map<String, Object>> root = dao.listChildren(userId, 0);
        java.util.Set<String> names = new java.util.HashSet<String>();
        int docs = -1;
        for (Map<String, Object> x : root) {
            String nm = String.valueOf(x.get("name"));
            names.add(nm);
            if ("我的文档".equals(nm)) docs = ((Number) x.get("id")).intValue();
        }
        if (docs < 0) docs = dao.addDir(userId, 0, "我的文档");
        String[] std = { "图片", "音乐", "视频", "下载" };
        for (String d : std) if (!names.contains(d)) dao.addDir(userId, 0, d);
        if (root.isEmpty()) {
            dao.addTextFile(userId, docs, "欢迎.txt",
                    "欢迎使用 CloudDesk OS！\r\n\r\n"
                    + "这是一个运行在浏览器里的网页桌面系统。\r\n"
                    + "试试：打开终端输入 help；也可以在文件管理器里上传自己的音乐和视频。\r\n\r\n-- CloudDesk 团队");
        }
    }

    /** 查节点（供 Servlet 校验用） */
    public dto.FsNodeDTO findById(int userId, int id) { return dao.findById(userId, id); }    /** 列目录 */
    public List<Map<String, Object>> list(int userId, int parentId) {
        return dao.listChildren(userId, parentId);
    }

    /** 回收站列表 */
    public List<Map<String, Object>> trash(int userId) {
        return dao.listDeleted(userId);
    }

    /** 校验名字：长度 + 非法字符（防止建出打不开/破坏路径的节点） */
    private String checkName(String name) {
        if (name == null || name.trim().isEmpty()) return "名称不能为空";
        String n = name.trim();
        if (n.length() > 100) return "名称过长（最多 100 字符）";
        if (n.contains("/") || n.contains("\\")) return "名称不能包含斜杠";
        if (n.contains(":") || n.contains("*") || n.contains("?")
                || n.contains("\"") || n.contains("<") || n.contains(">") || n.contains("|"))
            return "名称含有非法字符";
        if (n.equals(".") || n.equals("..")) return "名称无效";
        return null;
    }

    /** 新建：返回错误信息，null 表示成功 */
    public String create(int userId, int parentId, String name, String type, String content) {
        String nameErr = checkName(name);
        if (nameErr != null) return nameErr;
        if (parentId != 0) {
            FsNodeDTO parent = dao.findById(userId, parentId);
            if (parent == null) return "父目录不存在";
            if (!"d".equals(parent.getType())) return "父节点不是目录";
        }
        name = name.trim();
        if (dao.nameExists(userId, parentId, name)) return "已存在同名项目";
        if ("d".equals(type)) {
            dao.addDir(userId, parentId, name.trim());
        } else {
            long size = content == null ? 0 : content.getBytes().length;
            if (!checkQuota(userId, size)) return "磁盘配额不足";
            dao.addTextFile(userId, parentId, name.trim(), content);
            userDao.addUsed(userId, size);
        }
        return null;
    }

    /** 保存文件内容：返回错误信息，null 表示成功 */
    public String saveContent(int userId, int id, String content) {
        FsNodeDTO n = dao.findById(userId, id);
        if (n == null || !"f".equals(n.getType())) return "文件不存在";
        if (n.getPath() != null && !n.getPath().isEmpty()) {
            /* 上传的文本文件：修改写回磁盘，保持下载/播放一致 */
            byte[] data = (content == null ? "" : content).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            if (data.length > 2 * 1024 * 1024) return "文件过大，不能在此编辑";
            long delta = data.length - n.getFsize();
            if (delta > 0 && !checkQuota(userId, delta)) return "磁盘配额不足";
            try {
                java.io.File diskFile = util.UploadPath.resolve(CTX, n.getPath());
                if (diskFile == null || !diskFile.isFile()) return "磁盘文件已丢失";
                java.nio.file.Files.write(diskFile.toPath(), data);
            } catch (Exception e) {
                return "写入磁盘失败: " + e.getMessage();
            }
            dao.update("UPDATE fsnode SET fsize=? WHERE id=?", new Object[]{ (long) data.length, id });
            userDao.addUsed(userId, delta);
            return null;
        }
        long newSize = content == null ? 0 : content.getBytes().length;
        long delta = newSize - n.getFsize();
        if (delta > 0 && !checkQuota(userId, delta)) return "磁盘配额不足";
        dao.saveContent(userId, id, content);
        userDao.addUsed(userId, delta);
        return null;
    }

    /** 重命名 */
    public String rename(int userId, int id, String name) {
        String nameErr = checkName(name);
        if (nameErr != null) return nameErr;
        FsNodeDTO n = dao.findById(userId, id);
        if (n == null) return "节点不存在";
        if (dao.nameExists(userId, n.getParentId(), name.trim())) return "已存在同名项目";
        dao.rename(userId, id, name.trim());
        return null;
    }

    /** 移入回收站（连子树一起标记） */
    public void trash(int userId, int id) {
        markTree(userId, id, "y");
    }

    /** 从回收站还原（连子树） */
    /** 返回错误信息；null 表示成功 */
    public String restore(int userId, int id) {
        /* 若父目录仍在回收站，禁止单独还原子项，否则会出现
           deleted='n' 但 parent deleted='y' 的幽灵节点 */
        dto.FsNodeDTO n = dao.findByIdWithDeleted(userId, id);
        if (n == null) return "节点不存在";
        int pid = n.getParentId();
        while (pid != 0) {
            dto.FsNodeDTO parent = dao.findByIdWithDeleted(userId, pid);
            if (parent == null) break;
            if ("y".equals(parent.getDeleted())) return "请先还原上级目录";
            pid = parent.getParentId();
        }
        markTree(userId, id, "n");
        return null;
    }

    private void markTree(int userId, int id, String deleted) {
        if (id <= 0) return;   /* 0 是根标记，不是真实节点：绝不允许递归整棵树 */
        dao.setDeleted(userId, id, deleted);
        for (Map<String, Object> child : dao.findChildren(userId, id, deleted.equals("y") ? "n" : "y")) {
            markTree(userId, ((Number) child.get("id")).intValue(), deleted);
        }
    }

    /** 彻底删除（连子树），释放配额，返回释放的字节数 */
    public long destroy(int userId, int id) {
        if (id <= 0) return 0;
        long freed = 0;
        FsNodeDTO n = dao.findById(userId, id);
        if (n == null) return 0;
        // 先递归处理子节点
        for (Map<String, Object> child : dao.findChildren(userId, id, n.getDeleted())) {
            freed += destroy(userId, ((Number) child.get("id")).intValue());
        }
        if ("f".equals(n.getType())) freed += n.getFsize();
        /* 上传的二进制文件：先删磁盘物理文件，避免永久泄漏。
           路径可能是历史遗留的绝对路径，UploadPath 会自动纠正到当前应用目录。 */
        if (n.getPath() != null && !n.getPath().isEmpty()) {
            try {
                java.io.File pf = util.UploadPath.resolve(CTX, n.getPath());
                if (pf != null) pf.delete();
            } catch (Exception ignore) { }
        }
        dao.delete(userId, id);
        return freed;
    }

    /** 取节点 */
    public FsNodeDTO get(int userId, int id) {
        return dao.findById(userId, id);
    }

    /** 配额检查 */
    public boolean checkQuota(int userId, long delta) {
        UserDao ud = new UserDao();
        dto.UserDTO u = ud.findById(userId);
        return u != null && u.getUsed() + delta <= u.getQuota();
    }

    /** 统计节点树的总字节数（下载时算 fsize 用） */
    public long treeSize(int userId, int id) {
        FsNodeDTO n = dao.findById(userId, id);
        if (n == null) return 0;
        long total = "f".equals(n.getType()) ? n.getFsize() : 0;
        for (Map<String, Object> child : dao.findChildren(userId, id, n.getDeleted())) {
            total += treeSize(userId, ((Number) child.get("id")).intValue());
        }
        return total;
    }

    /** 收集节点树的所有文件 id（打包下载清单） */
    public List<Integer> collectIds(int userId, int id) {
        List<Integer> ids = new ArrayList<Integer>();
        collect(userId, id, ids);
        return ids;
    }

    private void collect(int userId, int id, List<Integer> ids) {
        FsNodeDTO n = dao.findById(userId, id);
        if (n == null) return;
        ids.add(id);
        for (Map<String, Object> child : dao.findChildren(userId, id, n.getDeleted())) {
            collect(userId, ((Number) child.get("id")).intValue(), ids);
        }
    }

    /** 移动节点到目标目录（目录不能移入自身或其后代） */
    public String move(int userId, int id, int targetParentId) {
        FsNodeDTO n = dao.findById(userId, id);
        if (n == null) return "节点不存在";
        if (n.getParentId() == targetParentId) return null;
        if (isSelfOrDescendant(userId, id, targetParentId)) return "不能移动到自身或其子目录中";
        if (targetParentId != 0) {
            FsNodeDTO target = dao.findById(userId, targetParentId);
            if (target == null) return "目标目录不存在";
            if (!"d".equals(target.getType())) return "目标不是目录";
        }
        if (dao.nameExists(userId, targetParentId, n.getName())) return "目标目录已存在同名项目";
        dao.move(userId, id, targetParentId);
        return null;
    }

    /** 复制节点（目录递归），targetName 为空时沿用源名，重名自动加后缀 */
    public String copy(int userId, int id, int targetParentId, String targetName) {
        FsNodeDTO n = dao.findById(userId, id);
        if (n == null) return "节点不存在";
        if (targetParentId != 0) {
            FsNodeDTO target = dao.findById(userId, targetParentId);
            if (target == null) return "目标目录不存在";
            if (!"d".equals(target.getType())) return "目标不是目录";
        }
        if (isSelfOrDescendant(userId, id, targetParentId)) return "不能复制到自身或其子目录中";
        String name = targetName == null || targetName.trim().isEmpty() ? n.getName() : targetName.trim();
        int[] rootRef = { -1 };
        long[] added = { 0 };
        String err = copyTree(userId, id, targetParentId, uniqueName(userId, targetParentId, name), rootRef, added);
        if (err != null) {
            /* 中途失败回滚：删掉已复制的部分，配额扣减复原，避免半复制 + 白扣空间 */
            if (rootRef[0] > 0) {
                for (Integer cid : collectIds(userId, rootRef[0])) {
                    try { dao.delete(userId, cid); } catch (Exception ignore) { }
                }
            }
            if (added[0] > 0) userDao.addUsed(userId, -added[0]);
            return err;
        }
        return null;
    }

    /** 判断 target 是否为 src 自身或其后代 */
    private boolean isSelfOrDescendant(int userId, int srcId, int targetId) {
        for (FsNodeDTO cur = dao.findById(userId, targetId); cur != null; ) {
            if (cur.getId() == srcId) return true;
            if (cur.getParentId() == 0) return false;
            cur = dao.findById(userId, cur.getParentId());
        }
        return false;
    }

    private String copyTree(int userId, int srcId, int parentId, String name, int[] rootRef, long[] added) {
        FsNodeDTO n = dao.findById(userId, srcId);
        if (n == null) return "源节点不存在";
        int newId;
        if ("d".equals(n.getType())) {
            newId = dao.addDir(userId, parentId, name);
            if (rootRef[0] < 0) rootRef[0] = newId;
            for (Map<String, Object> child : dao.findChildren(userId, srcId, "n")) {
                String err = copyTree(userId, ((Number) child.get("id")).intValue(),
                        newId, (String) child.get("name"), rootRef, added);
                if (err != null) return err;
            }
        } else {
            if (!checkQuota(userId, n.getFsize())) return "磁盘配额不足";
            if (n.getPath() != null && !n.getPath().isEmpty()) {
                /* 复制二进制：物理文件也要复制一份，不能共享原路径 */
                String newPath = duplicateDiskFile(n.getPath());
                if (newPath == null) return "复制物理文件失败，已中止（避免两个节点共享同一文件）";
                newId = dao.addBinFile(userId, parentId, name, newPath, n.getFsize());
            } else {
                newId = dao.addTextFile(userId, parentId, name, n.getContent());
            }
            if (rootRef[0] < 0) rootRef[0] = newId;
            userDao.addUsed(userId, n.getFsize());
            added[0] += n.getFsize();
        }
        return null;
    }

    /** 复制磁盘文件，返回新路径；失败返回 null（调用方回退为原路径） */
    private String duplicateDiskFile(String srcPath) {
        try {
            /* srcPath 是库里存的相对路径（uploads/<uid>/<file>），必须解析到应用目录 */
            java.io.File src = util.UploadPath.resolve(CTX, srcPath);
            if (src == null || !src.isFile()) return null;
            String nm = src.getName();
            int dot = nm.lastIndexOf('.');
            String suffix = dot > 0 ? nm.substring(dot) : "";
            java.io.File dst = new java.io.File(src.getParentFile(),
                    System.currentTimeMillis() + "_copy" + suffix);
            java.nio.file.Files.copy(src.toPath(), dst.toPath(),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            /* 返回相对路径，与原文件保持同一套存储格式 */
            return util.UploadPath.toRelative(dst.getAbsolutePath());
        } catch (Exception e) {
            return null;
        }
    }

    private String uniqueName(int userId, int parentId, String name) {
        if (!dao.nameExists(userId, parentId, name)) return name;
        int i = 2;
        while (dao.nameExists(userId, parentId, name + " (" + i + ")")) i++;
        return name + " (" + i + ")";
    }
}
