package dao;

import java.util.List;
import java.util.Map;

import dto.UserDTO;

public class UserDao extends BaseDao {

    /** 用户名是否已存在 */
    public boolean exists(String username) {
        String sql = "select id from user where username = ?";
        return select(sql, new Object[]{username}).size() > 0;
    }

    /** 按用户名取用户（含密码，用于登录校验） */
    public UserDTO findByUsername(String username) {
        String sql = "select * from user where username = ?";
        List<Map<String, Object>> rows = select(sql, new Object[]{username});
        return rows.isEmpty() ? null : map(rows.get(0));
    }

    /** 按 id 取用户 */
    public UserDTO findById(int userId) {
        List<Map<String, Object>> rows = select("select * from user where id = ?",
                new Object[]{userId});
        return rows.isEmpty() ? null : map(rows.get(0));
    }

    /** 注册 */
    public int addUser(String username, String encodedPwd) {
        String sql = "insert into user (username, password) values (?, ?)";
        return insert(sql, new Object[]{username, encodedPwd});
    }

    /** 修改密码 */
    public void updatePassword(int userId, String encodedPwd) {
        update("update user set password = ? where id = ?",
                new Object[]{encodedPwd, userId});
    }

    /** 保存个性化设置 */
    public void updateSettings(int userId, int wallpaper, String accent) {
        update("update user set wallpaper = ?, accent = ? where id = ?",
                new Object[]{wallpaper, accent, userId});
    }

    /** 累加已用空间（上传为正，删除/卸载为负） */
    public void addUsed(int userId, long delta) {
        update("update user set used = used + ? where id = ?",
                new Object[]{delta, userId});
    }

    private UserDTO map(Map<String, Object> r) {
        UserDTO u = new UserDTO();
        u.setId(((Number) r.get("id")).intValue());
        u.setUsername((String) r.get("username"));
        u.setPassword((String) r.get("password"));
        u.setQuota(((Number) r.get("quota")).longValue());
        u.setUsed(((Number) r.get("used")).longValue());
        u.setWallpaper(((Number) r.get("wallpaper")).intValue());
        u.setAccent((String) r.get("accent"));
        return u;
    }
}
