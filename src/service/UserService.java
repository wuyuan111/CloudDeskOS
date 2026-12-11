package service;

import dao.UserDao;
import dto.UserDTO;
import util.MD5Util;

/**
 * 用户业务层：登录 / 注册 / 设置。
 * 参考课程项目的写法，Service 直接持有 request/response 完成跳转或输出。
 */
public class UserService {

    private UserDao dao = new UserDao();

    /** 注册：成功返回用户 id，失败返回负数（-1 用户名为空 / -2 已存在） */
    public int register(String username, String password) {
        if (username == null || username.trim().isEmpty()
                || password == null || password.length() < 3) {
            return -1;
        }
        username = username.trim();
        if (dao.exists(username)) return -2;
        return dao.addUser(username, MD5Util.encode(password));
    }

    /** 登录：成功返回用户，失败返回 null */
    public UserDTO login(String username, String password) {
        if (username == null || password == null) return null;
        UserDTO u = dao.findByUsername(username.trim());
        if (u != null && u.getPassword().equals(MD5Util.encode(password))) {
            return u;
        }
        return null;
    }

    /** 修改密码 */
    public boolean changePassword(int userId, String oldPwd, String newPwd) {
        if (newPwd == null || newPwd.length() < 3) return false;
        UserDTO u = new UserDao().findById(userId);
        if (u == null || !u.getPassword().equals(MD5Util.encode(oldPwd))) return false;
        new UserDao().updatePassword(userId, MD5Util.encode(newPwd));
        return true;
    }

    /** 保存个性化设置 */
    public void saveSettings(int userId, int wallpaper, String accent) {
        new UserDao().updateSettings(userId, wallpaper, accent);
    }

    /** 按 id 取用户 */
    public UserDTO findById(int userId) {
        return new UserDao().findById(userId);
    }
}
