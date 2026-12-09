package com.hearttodo.dao;

import com.hearttodo.db.Database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * JDBC DAO for Creative Vault items (TEXT notes, IMAGE uploads, and DRAWING canvas art).
 */
public final class VaultDao {

    public List<Map<String, Object>> listByUser(int userId, String itemType, Integer taskId) throws SQLException {
        List<Map<String, Object>> items = new ArrayList<>();
        StringBuilder sql = new StringBuilder(
                "SELECT v.*, t.title AS task_title FROM creative_vault v "
                        + "LEFT JOIN tasks t ON v.task_id = t.id WHERE v.user_id = ? ");
        if (itemType != null && !itemType.isBlank() && !"ALL".equalsIgnoreCase(itemType)) {
            sql.append("AND v.item_type = ? ");
        }
        if (taskId != null && taskId > 0) {
            sql.append("AND v.task_id = ? ");
        }
        sql.append("ORDER BY v.is_favorite DESC, v.created_at DESC");

        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, userId);
            if (itemType != null && !itemType.isBlank() && !"ALL".equalsIgnoreCase(itemType)) {
                ps.setString(idx++, normalizeType(itemType));
            }
            if (taskId != null && taskId > 0) {
                ps.setInt(idx, taskId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapVaultItem(rs));
                }
            }
        }
        return items;
    }

    public Map<String, Object> create(int userId, Integer taskId, String itemType, String title,
                                      String textContent, String mediaData, String colorTag,
                                      boolean isFavorite) throws SQLException {
        String cleanType = normalizeType(itemType);
        String cleanTitle = (title == null || title.isBlank()) ? "Untitled Creation" : title.trim();
        String cleanColor = (colorTag == null || colorTag.isBlank()) ? "#ffe4ec" : colorTag.trim();

        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                Integer validTaskId = verifyTaskOwnership(con, userId, taskId);
                int id;
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO creative_vault (user_id, task_id, item_type, title, text_content, media_data, color_tag, is_favorite) VALUES (?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, userId);
                    if (validTaskId == null) {
                        ps.setNull(2, Types.INTEGER);
                    } else {
                        ps.setInt(2, validTaskId);
                    }
                    ps.setString(3, cleanType);
                    ps.setString(4, cleanTitle);
                    ps.setString(5, textContent);
                    ps.setString(6, mediaData);
                    ps.setString(7, cleanColor);
                    ps.setBoolean(8, isFavorite);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        id = keys.getInt(1);
                    }
                }

                Map<String, Object> created = findById(con, userId, id);
                TaskDao.recordUndo(con, userId, "CREATE_VAULT", "VAULT", id,
                        "Saved " + cleanType.toLowerCase() + " \"" + cleanTitle + "\"", created);
                con.commit();
                return created;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    public Map<String, Object> toggleFavorite(int userId, int id) throws SQLException {
        try (Connection con = Database.getConnection()) {
            Map<String, Object> item = findById(con, userId, id);
            if (item == null) return null;
            boolean nextFav = !Boolean.TRUE.equals(item.get("isFavorite"));
            try (PreparedStatement ps = con.prepareStatement(
                    "UPDATE creative_vault SET is_favorite = ? WHERE id = ? AND user_id = ?")) {
                ps.setBoolean(1, nextFav);
                ps.setInt(2, id);
                ps.setInt(3, userId);
                ps.executeUpdate();
            }
            return findById(con, userId, id);
        }
    }

    public boolean delete(int userId, int id) throws SQLException {
        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                Map<String, Object> before = findById(con, userId, id);
                if (before == null) {
                    con.rollback();
                    return false;
                }
                try (PreparedStatement ps = con.prepareStatement(
                        "DELETE FROM creative_vault WHERE id = ? AND user_id = ?")) {
                    ps.setInt(1, id);
                    ps.setInt(2, userId);
                    ps.executeUpdate();
                }
                TaskDao.recordUndo(con, userId, "DELETE_VAULT", "VAULT", id,
                        "Deleted " + String.valueOf(before.get("itemType")).toLowerCase()
                                + " \"" + before.get("title") + "\"", before);
                con.commit();
                return true;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    static Integer verifyTaskOwnership(Connection con, int userId, Integer taskId) throws SQLException {
        if (taskId == null || taskId <= 0) return null;
        try (PreparedStatement ps = con.prepareStatement("SELECT id FROM tasks WHERE id = ? AND user_id = ?")) {
            ps.setInt(1, taskId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? taskId : null;
            }
        }
    }

    static Map<String, Object> findById(Connection con, int userId, int id) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT v.*, t.title AS task_title FROM creative_vault v LEFT JOIN tasks t ON v.task_id = t.id WHERE v.id = ? AND v.user_id = ?")) {
            ps.setInt(1, id);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return mapVaultItem(rs);
            }
        }
    }

    private static String normalizeType(String type) {
        if (type == null) return "TEXT";
        return switch (type.trim().toUpperCase()) {
            case "IMAGE" -> "IMAGE";
            case "DRAWING" -> "DRAWING";
            default -> "TEXT";
        };
    }

    private static Map<String, Object> mapVaultItem(ResultSet rs) throws SQLException {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("id", rs.getInt("id"));
        item.put("userId", rs.getInt("user_id"));
        int tid = rs.getInt("task_id");
        item.put("taskId", rs.wasNull() ? null : tid);
        item.put("taskTitle", rs.getString("task_title"));
        item.put("itemType", rs.getString("item_type"));
        item.put("title", rs.getString("title"));
        item.put("textContent", rs.getString("text_content"));
        item.put("mediaData", rs.getString("media_data"));
        item.put("colorTag", rs.getString("color_tag"));
        item.put("isFavorite", rs.getBoolean("is_favorite"));
        item.put("createdAt", rs.getTimestamp("created_at").toString());
        return item;
    }
}
