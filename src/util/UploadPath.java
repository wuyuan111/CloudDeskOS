package util;

import java.io.File;

import javax.servlet.ServletContext;

/**
 * 上传文件路径解析工具。
 *
 * 数据库里只存相对路径（uploads/<userId>/<文件名>），
 * 真正的磁盘位置在运行时用 ServletContext.getRealPath 解析。
 *
 * 这样做的原因：
 *   1. 部署目录（Tomcat webapps）变化或重新部署后，存的绝对路径会全部失效；
 *   2. 源码目录与部署目录会各留一份物理文件，互相不一致；
 *   3. Windows 路径里的反斜杠在 SQL 里是转义字符，容易写出损坏的路径。
 */
public final class UploadPath {

    private UploadPath() { }

    /** 相对路径前缀 */
    public static final String PREFIX = "uploads/";

    /** 存库用：转成相对路径 */
    public static String toRelative(String absOrRel) {
        if (absOrRel == null || absOrRel.isEmpty()) return absOrRel;
        String s = absOrRel.replace('\\', '/');
        int i = s.lastIndexOf(PREFIX);
        if (i >= 0) return s.substring(i);
        return s;
    }

    /**
     * 解析为磁盘绝对路径。
     * relPath 可以是新的相对路径，也可以是历史遗留的绝对路径（自动纠正到当前应用目录）。
     */
    public static File resolve(ServletContext ctx, String path) {
        if (path == null || path.isEmpty()) return null;
        String rel = toRelative(path);
        if (rel == null || rel.isEmpty()) return null;
        if (rel.startsWith("/")) rel = rel.substring(1);
        String real = ctx.getRealPath("/WEB-INF/" + rel);
        if (real == null) {
            // 应用未展开时退回相对当前工作目录
            real = new File("WEB-INF/" + rel).getAbsolutePath();
        }
        return new File(real);
    }

    /** 物理文件是否存在 */
    public static boolean exists(ServletContext ctx, String path) {
        File f = resolve(ctx, path);
        return f != null && f.isFile();
    }
}
