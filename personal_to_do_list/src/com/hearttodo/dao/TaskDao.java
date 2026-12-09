package com.hearttodo.dao;

import com.hearttodo.db.Database;
import com.hearttodo.util.JsonUtil;

import java.sql.Connection;
import java.sql.Date;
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
 * JDBC DAO for tasks, priority ordering, and automatic transactional undo_history snapshots.
 */
public final class TaskDao {

    public List<Map<String, Object>> listByUser(int userId) throws SQLException {
        List<Map<String, Object>> list = new ArrayList<>();
        String sql = """
            SELECT t.*,
              (SELECT COUNT(*) FROM creative_vault v WHERE v.task_id = t.id AND v.user_id = t.user_id) AS attachment_count
            FROM tasks t
            WHERE t.user_id = ?
            ORDER BY t.is_pinned DESC,
                     CASE t.status WHEN 'COMPLETED' THEN 1 ELSE 0 END ASC,
                     FIELD(t.priority, 'HIGH', 'MEDIUM', 'LOW'),
                     t.created_at DESC
            """;
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapTask(rs));
                }
            }
        }
        return list;
    }

    public Map<String, Object> create(int userId, String title, String description, String priority,
                                      String status, String category, String dueDate,
                                      String moodHeart, boolean pinned) throws SQLException {
        String cleanPriority = normalizePriority(priority);
        String cleanStatus = normalizeStatus(status);
        String cleanCat = (category == null || category.isBlank()) ? "Personal" : category.trim();
        String cleanMood = (moodHeart == null || moodHeart.isBlank()) ? "sparkle" : moodHeart.trim();

        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                int taskId;
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO tasks (user_id, title, description, priority, status, category, due_date, mood_heart, is_pinned) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, userId);
                    ps.setString(2, title.trim());
                    ps.setString(3, description == null ? "" : description.trim());
                    ps.setString(4, cleanPriority);
                    ps.setString(5, cleanStatus);
                    ps.setString(6, cleanCat);
                    setNullableDate(ps, 7, dueDate);
                    ps.setString(8, cleanMood);
                    ps.setBoolean(9, pinned);
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        taskId = keys.getInt(1);
                    }
                }

                Map<String, Object> created = findById(con, userId, taskId);
                recordUndo(con, userId, "CREATE_TASK", "TASK", taskId,
                        "Created task \"" + title.trim() + "\"", created);
                con.commit();
                return created;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    public Map<String, Object> update(int userId, int taskId, String title, String description, String priority,
                                      String status, String category, String dueDate,
                                      String moodHeart, boolean pinned) throws SQLException {
        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                Map<String, Object> before = findById(con, userId, taskId);
                if (before == null) {
                    con.rollback();
                    return null;
                }

                String cleanPriority = normalizePriority(priority);
                String cleanStatus = normalizeStatus(status);
                String cleanCat = (category == null || category.isBlank()) ? "Personal" : category.trim();
                String cleanMood = (moodHeart == null || moodHeart.isBlank()) ? "sparkle" : moodHeart.trim();

                try (PreparedStatement ps = con.prepareStatement(
                        "UPDATE tasks SET title = ?, description = ?, priority = ?, status = ?, category = ?, due_date = ?, mood_heart = ?, is_pinned = ? WHERE id = ? AND user_id = ?")) {
                    ps.setString(1, title.trim());
                    ps.setString(2, description == null ? "" : description.trim());
                    ps.setString(3, cleanPriority);
                    ps.setString(4, cleanStatus);
                    ps.setString(5, cleanCat);
                    setNullableDate(ps, 6, dueDate);
                    ps.setString(7, cleanMood);
                    ps.setBoolean(8, pinned);
                    ps.setInt(9, taskId);
                    ps.setInt(10, userId);
                    ps.executeUpdate();
                }

                recordUndo(con, userId, "UPDATE_TASK", "TASK", taskId,
                        "Updated task \"" + before.get("title") + "\"", before);
                Map<String, Object> after = findById(con, userId, taskId);
                con.commit();
                return after;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    public Map<String, Object> toggleStatus(int userId, int taskId, String nextStatus) throws SQLException {
        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                Map<String, Object> before = findById(con, userId, taskId);
                if (before == null) {
                    con.rollback();
                    return null;
                }
                String target = nextStatus != null && !nextStatus.isBlank()
                        ? normalizeStatus(nextStatus)
                        : ("COMPLETED".equals(before.get("status")) ? "PENDING" : "COMPLETED");

                try (PreparedStatement ps = con.prepareStatement(
                        "UPDATE tasks SET status = ? WHERE id = ? AND user_id = ?")) {
                    ps.setString(1, target);
                    ps.setInt(2, taskId);
                    ps.setInt(3, userId);
                    ps.executeUpdate();
                }

                recordUndo(con, userId, "TOGGLE_STATUS", "TASK", taskId,
                        "Marked \"" + before.get("title") + "\" as " + target.replace('_', ' '), before);
                Map<String, Object> after = findById(con, userId, taskId);
                con.commit();
                return after;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    public Map<String, Object> togglePin(int userId, int taskId) throws SQLException {
        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                Map<String, Object> before = findById(con, userId, taskId);
                if (before == null) {
                    con.rollback();
                    return null;
                }
                boolean nextPin = !Boolean.TRUE.equals(before.get("isPinned"));
                try (PreparedStatement ps = con.prepareStatement(
                        "UPDATE tasks SET is_pinned = ? WHERE id = ? AND user_id = ?")) {
                    ps.setBoolean(1, nextPin);
                    ps.setInt(2, taskId);
                    ps.setInt(3, userId);
                    ps.executeUpdate();
                }
                recordUndo(con, userId, "UPDATE_TASK", "TASK", taskId,
                        (nextPin ? "Pinned \"" : "Unpinned \"") + before.get("title") + "\"", before);
                Map<String, Object> after = findById(con, userId, taskId);
                con.commit();
                return after;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    public boolean delete(int userId, int taskId) throws SQLException {
        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                Map<String, Object> before = findById(con, userId, taskId);
                if (before == null) {
                    con.rollback();
                    return false;
                }
                try (PreparedStatement ps = con.prepareStatement("DELETE FROM tasks WHERE id = ? AND user_id = ?")) {
                    ps.setInt(1, taskId);
                    ps.setInt(2, userId);
                    ps.executeUpdate();
                }
                recordUndo(con, userId, "DELETE_TASK", "TASK", taskId,
                        "Deleted task \"" + before.get("title") + "\"", before);
                con.commit();
                return true;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    static Map<String, Object> findById(Connection con, int userId, int taskId) throws SQLException {
        String sql = """
            SELECT t.*,
              (SELECT COUNT(*) FROM creative_vault v WHERE v.task_id = t.id AND v.user_id = t.user_id) AS attachment_count
            FROM tasks t WHERE t.id = ? AND t.user_id = ?
            """;
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setInt(1, taskId);
            ps.setInt(2, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return mapTask(rs);
            }
        }
    }

    static void recordUndo(Connection con, int userId, String actionType, String entityType,
                           int entityId, String summary, Map<String, Object> snapshot) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO undo_history (user_id, action_type, entity_type, entity_id, summary, snapshot_json, is_undone) VALUES (?, ?, ?, ?, ?, ?, 0)")) {
            ps.setInt(1, userId);
            ps.setString(2, actionType);
            ps.setString(3, entityType);
            ps.setInt(4, entityId);
            ps.setString(5, summary.length() > 250 ? summary.substring(0, 250) : summary);
            ps.setString(6, JsonUtil.stringify(snapshot));
            ps.executeUpdate();
        }
    }

    static void setNullableDate(PreparedStatement ps, int idx, String dueDate) throws SQLException {
        if (dueDate == null || dueDate.isBlank()) {
            ps.setNull(idx, Types.DATE);
        } else {
            try {
                ps.setDate(idx, Date.valueOf(dueDate.trim()));
            } catch (IllegalArgumentException e) {
                ps.setNull(idx, Types.DATE);
            }
        }
    }

    static String normalizePriority(String p) {
        if (p == null) return "MEDIUM";
        return switch (p.trim().toUpperCase()) {
            case "HIGH" -> "HIGH";
            case "LOW" -> "LOW";
            default -> "MEDIUM";
        };
    }

    static String normalizeStatus(String s) {
        if (s == null) return "PENDING";
        return switch (s.trim().toUpperCase()) {
            case "IN_PROGRESS" -> "IN_PROGRESS";
            case "COMPLETED" -> "COMPLETED";
            default -> "PENDING";
        };
    }

    private static Map<String, Object> mapTask(ResultSet rs) throws SQLException {
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("id", rs.getInt("id"));
        t.put("userId", rs.getInt("user_id"));
        t.put("title", rs.getString("title"));
        t.put("description", rs.getString("description"));
        t.put("priority", rs.getString("priority"));
        t.put("status", rs.getString("status"));
        t.put("category", rs.getString("category"));
        Date d = rs.getDate("due_date");
        t.put("dueDate", d == null ? "" : d.toString());
        t.put("moodHeart", rs.getString("mood_heart"));
        t.put("isPinned", rs.getBoolean("is_pinned"));
        t.put("attachmentCount", rs.getInt("attachment_count"));
        t.put("createdAt", rs.getTimestamp("created_at").toString());
        t.put("updatedAt", rs.getTimestamp("updated_at").toString());
        return t;
    }
}
