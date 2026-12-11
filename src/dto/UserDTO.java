package dto;

/** 用户实体模型（命名习惯参考课程项目 DTO 后缀） */
public class UserDTO {
    private int id;
    private String username;
    private String password;
    private long quota;      // 磁盘配额（字节）
    private long used;       // 已用空间（字节）
    private int wallpaper;   // 壁纸编号
    private String accent;   // 主题色

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getPassword() { return password; }
    public void setPassword(String password) { this.password = password; }
    public long getQuota() { return quota; }
    public void setQuota(long quota) { this.quota = quota; }
    public long getUsed() { return used; }
    public void setUsed(long used) { this.used = used; }
    public int getWallpaper() { return wallpaper; }
    public void setWallpaper(int wallpaper) { this.wallpaper = wallpaper; }
    public String getAccent() { return accent; }
    public void setAccent(String accent) { this.accent = accent; }
}
