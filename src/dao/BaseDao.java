package dao;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据库访问基类：仿照课程参考项目的 BaseDao 模式，
 * 内置简易连接池，子类通过 select / update / insert 执行 SQL。
 */
public class BaseDao {

    private static final String URL =
            "jdbc:mysql://localhost:3306/clouddesk?useUnicode=true&characterEncoding=UTF-8"
            + "&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=GMT%2B8";
    private static final String USER = "root";
    private static final String PWD = "123456";

    private static final ArrayList<Connection> pool = new ArrayList<Connection>();

    /** 获取连接（简易连接池） */
    public static synchronized Connection getConnection() {
        try {
            /* 池中旧连接可能已被 MySQL 侧断开：逐个校验，失效的丢弃 */
            while (!pool.isEmpty()) {
                Connection c = pool.remove(0);
                try {
                    if (c.isValid(2)) return c;
                } catch (Exception ignore) { }
                try { c.close(); } catch (Exception ignore) { }
            }
            Class.forName("com.mysql.cj.jdbc.Driver");
            return DriverManager.getConnection(URL, USER, PWD);
        } catch (Exception e) {
            throw new RuntimeException("获取数据库连接失败", e);
        }
    }

    /** 归还连接 */
    public static synchronized void release(Connection con) {
        if (con == null) return;
        if (pool.size() < 5) {
            pool.add(con);
        } else {
            /* 池已满：必须关闭，否则每条连接都会泄漏，最终打满 max_connections */
            try { con.close(); } catch (Exception ignore) { }
        }
    }

    /** 查询：返回字段名 -> 值 的列表 */
    public List<Map<String, Object>> select(String sql, Object[] params) {
        Connection con = getConnection();
        try (PreparedStatement pst = con.prepareStatement(sql)) {
            bind(pst, params);
            try (ResultSet rs = pst.executeQuery()) {
                ResultSetMetaData md = rs.getMetaData();
                int n = md.getColumnCount();
                List<Map<String, Object>> list = new ArrayList<Map<String, Object>>();
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<String, Object>();
                    for (int i = 1; i <= n; i++) {
                        row.put(md.getColumnLabel(i), rs.getObject(i));
                    }
                    list.add(row);
                }
                return list;
            }
        } catch (SQLException e) {
            throw new RuntimeException("查询失败（数据库异常）", e);
        } finally {
            release(con);
        }
    }

    /** 增删改，返回受影响行数 */
    public int update(String sql, Object[] params) {
        Connection con = getConnection();
        try (PreparedStatement pst = con.prepareStatement(sql)) {
            bind(pst, params);
            return pst.executeUpdate();
        } catch (SQLException e) {
            throw new RuntimeException("更新失败（数据库异常）", e);
        } finally {
            release(con);
        }
    }

    /** 插入并返回自增主键 */
    public int insert(String sql, Object[] params) {
        Connection con = getConnection();
        try (PreparedStatement pst = con.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            bind(pst, params);
            pst.executeUpdate();
            try (ResultSet rs = pst.getGeneratedKeys()) {
                return rs.next() ? rs.getInt(1) : -1;
            }
        } catch (SQLException e) {
            throw new RuntimeException("插入失败（数据库异常）", e);
        } finally {
            release(con);
        }
    }

    private void bind(PreparedStatement pst, Object[] params) throws SQLException {
        if (params != null) {
            for (int i = 0; i < params.length; i++) {
                pst.setObject(i + 1, params[i]);
            }
        }
    }
}
