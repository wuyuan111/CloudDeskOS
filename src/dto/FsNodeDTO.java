package dto;

/** 虚拟文件系统节点 */
public class FsNodeDTO {
    private int id;
    private int userId;
    private int parentId;
    private String name;
    private String type;      // "d" 目录 / "f" 文件
    private String content;   // 文本文件内容
    private String path;      // 二进制文件磁盘路径
    private long fsize;
    private String deleted;   // "n" 正常 / "y" 在回收站

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public int getUserId() { return userId; }
    public void setUserId(int userId) { this.userId = userId; }
    public int getParentId() { return parentId; }
    public void setParentId(int parentId) { this.parentId = parentId; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getType() { return type; }
    public void setType(String type) { this.type = type; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public long getFsize() { return fsize; }
    public void setFsize(long fsize) { this.fsize = fsize; }
    public String getDeleted() { return deleted; }
    public void setDeleted(String deleted) { this.deleted = deleted; }
}
