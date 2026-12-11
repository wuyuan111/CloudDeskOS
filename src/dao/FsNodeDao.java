package dao;

import java.util.List;
import java.util.Map;

import dto.FsNodeDTO;

public class FsNodeDao extends BaseDao {

    /** 列出某目录下未删除的节点 */
    public List<Map<String, Object>> listChildren(int userId, int parentId) {
        String sql = "select * from fsnode where user_id = ? and parent_id = ? and deleted = 'n' order by type desc, name";
        return select(sql, new Object[]{userId, parentId});
    }

    /** 列出回收站 */
    public List<Map<String, Object>> listDeleted(int userId) {
        String sql = "select * from fsnode where user_id = ? and deleted = 'y' order by name";
        return select(sql, new Object[]{userId});
    }

    /** 按 id 取节点（限定属于该用户） */
    /** 查节点（含回收站里的），用于还原时检查祖先状态 */
    public FsNodeDTO findByIdWithDeleted(int userId, int id) {
        List<Map<String, Object>> r = select(
                "SELECT id,user_id,parent_id,name,type,content,path,fsize,deleted,perms,link_target,created_at " +
                "FROM fsnode WHERE user_id=? AND id=?", new Object[]{ userId, id });
        return r.isEmpty() ? null : map(r.get(0));
    }

    public FsNodeDTO findById(int userId, int id) {
        String sql = "select * from fsnode where id = ? and user_id = ?";
        List<Map<String, Object>> rows = select(sql, new Object[]{id, userId});
        return rows.isEmpty() ? null : map(rows.get(0));
    }

    /** 目录下是否已有同名节点 */
    public boolean nameExists(int userId, int parentId, String name) {
        String sql = "select id from fsnode where user_id = ? and parent_id = ? and name = ? and deleted = 'n'";
        return select(sql, new Object[]{userId, parentId, name}).size() > 0;
    }

    /** 新建目录 */
    public int addDir(int userId, int parentId, String name) {
        String sql = "insert into fsnode (user_id, parent_id, name, type, fsize) values (?, ?, ?, 'd', 4096)";
        return insert(sql, new Object[]{userId, parentId, name});
    }

    /** 新建文本文件 */
    public int addTextFile(int userId, int parentId, String name, String content) {
        long size = content == null ? 0 : content.getBytes().length;
        String sql = "insert into fsnode (user_id, parent_id, name, type, content, fsize) values (?, ?, ?, 'f', ?, ?)";
        return insert(sql, new Object[]{userId, parentId, name, content, size});
    }

    /** 新建二进制文件（上传），磁盘路径存 path 列 */
    public int addBinFile(int userId, int parentId, String name, String diskPath, long size) {
        String sql = "insert into fsnode (user_id, parent_id, name, type, path, fsize) values (?, ?, ?, 'f', ?, ?)";
        return insert(sql, new Object[]{userId, parentId, name, diskPath, size});
    }

    /** 保存文本文件内容 */
    public void saveContent(int userId, int id, String content) {
        long size = content == null ? 0 : content.getBytes().length;
        String sql = "update fsnode set content = ?, fsize = ? where id = ? and user_id = ? and type = 'f'";
        update(sql, new Object[]{content, size, id, userId});
    }

    /** 重命名 */
    public void rename(int userId, int id, String name) {
        update("update fsnode set name = ? where id = ? and user_id = ?",
                new Object[]{name, id, userId});
    }

    /** 移动节点到目标目录 */
    public void move(int userId, int id, int parentId) {
        update("update fsnode set parent_id = ? where id = ? and user_id = ?",
                new Object[]{parentId, id, userId});
    }

    /** 移入 / 还原回收站 */
    public void setDeleted(int userId, int id, String deleted) {
        update("update fsnode set deleted = ? where id = ? and user_id = ?",
                new Object[]{deleted, id, userId});
    }

    /** 彻底删除 */
    public void delete(int userId, int id) {
        update("delete from fsnode where id = ? and user_id = ?", new Object[]{id, userId});
    }

    /** 查询子孙节点（递归彻底删除 / 统计空间时用） */
    public List<Map<String, Object>> findChildren(int userId, int parentId, String deleted) {
        String sql = "select * from fsnode where user_id = ? and parent_id = ? and deleted = ?";
        return select(sql, new Object[]{userId, parentId, deleted});
    }

    private FsNodeDTO map(Map<String, Object> r) {
        FsNodeDTO n = new FsNodeDTO();
        n.setId(((Number) r.get("id")).intValue());
        n.setUserId(((Number) r.get("user_id")).intValue());
        n.setParentId(((Number) r.get("parent_id")).intValue());
        n.setName((String) r.get("name"));
        n.setType((String) r.get("type"));
        n.setContent((String) r.get("content"));
        n.setPath((String) r.get("path"));
        n.setFsize(((Number) r.get("fsize")).longValue());
        n.setDeleted((String) r.get("deleted"));
        return n;
    }
}
