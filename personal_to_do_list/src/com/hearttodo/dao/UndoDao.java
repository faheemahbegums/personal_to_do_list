package com.hearttodo.dao;

import com.hearttodo.db.Database;
import com.hearttodo.util.JsonUtil;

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
 * JDBC DAO for reading and executing real MySQL rollbacks/restores from undo_history.
 */
public final class UndoDao {

    public List<Map<String, Object>> listByUser(int userId) throws SQLException {
        List<Map<String, Object>> list = new ArrayList<>();
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement(
                     "SELECT id, user_id, action_type, entity_type, entity_id, summary, is_undone, created_at "
                             + "FROM undo_history WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT 60")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", rs.getInt("id"));
                    row.put("userId", rs.getInt("user_id"));
                    row.put("actionType", rs.getString("action_type"));
                    row.put("entityType", rs.getString("entity_type"));
                    int eid = rs.getInt("entity_id");
                    row.put("entityId", rs.wasNull() ? null : eid);
                    row.put("summary", rs.getString("summary"));
                    row.put("isUndone", rs.getBoolean("is_undone"));
                    row.put("createdAt", rs.getTimestamp("created_at").toString());
                    list.add(row);
                }
            }
        }
        return list;
    }

    public Map<String, Object> undoLatest(int userId) throws SQLException {
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement(
                     "SELECT id FROM undo_history WHERE user_id = ? AND is_undone = 0 ORDER BY id DESC LIMIT 1")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return undoById(userId, rs.getInt("id"));
            }
        }
    }

    public Map<String, Object> undoById(int userId, int undoId) throws SQLException {
        try (Connection con = Database.getConnection()) {
            con.setAutoCommit(false);
            try {
                String actionType;
                String entityType;
                Integer entityId;
                String summary;
                String snapshotJson;
                boolean isUndone;

                try (PreparedStatement ps = con.prepareStatement(
                        "SELECT * FROM undo_history WHERE id = ? AND user_id = ?")) {
                    ps.setInt(1, undoId);
                    ps.setInt(2, userId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (!rs.next()) {
                            con.rollback();
                            return null;
                        }
                        actionType = rs.getString("action_type");
                        entityType = rs.getString("entity_type");
                        int eid = rs.getInt("entity_id");
                        entityId = rs.wasNull() ? null : eid;
                        summary = rs.getString("summary");
                        snapshotJson = rs.getString("snapshot_json");
                        isUndone = rs.getBoolean("is_undone");
                    }
                }

                if (isUndone) {
                    con.rollback();
                    Map<String, Object> res = new LinkedHashMap<>();
                    res.put("alreadyUndone", true);
                    res.put("summary", summary);
                    return res;
                }

                Map<String, Object> snap = JsonUtil.parseObject(snapshotJson);
                if ("TASK".equals(entityType)) {
                    undoTaskAction(con, userId, actionType, entityId, snap);
                } else if ("VAULT".equals(entityType)) {
                    undoVaultAction(con, userId, actionType, entityId, snap);
                }

                try (PreparedStatement mark = con.prepareStatement(
                        "UPDATE undo_history SET is_undone = 1 WHERE id = ? AND user_id = ?")) {
                    mark.setInt(1, undoId);
                    mark.setInt(2, userId);
                    mark.executeUpdate();
                }

                con.commit();
                Map<String, Object> res = new LinkedHashMap<>();
                res.put("undone", true);
                res.put("undoId", undoId);
                res.put("summary", summary);
                return res;
            } catch (SQLException e) {
                con.rollback();
                throw e;
            }
        }
    }

    public void clearHistory(int userId) throws SQLException {
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement("DELETE FROM undo_history WHERE user_id = ?")) {
            ps.setInt(1, userId);
            ps.executeUpdate();
        }
    }

    private void undoTaskAction(Connection con, int userId, String actionType, Integer entityId, Map<String, Object> snap)
            throws SQLException {
        switch (actionType) {
            case "CREATE_TASK" -> {
                if (entityId != null) {
                    try (PreparedStatement ps = con.prepareStatement("DELETE FROM tasks WHERE id = ? AND user_id = ?")) {
                        ps.setInt(1, entityId);
                        ps.setInt(2, userId);
                        ps.executeUpdate();
                    }
                }
            }
            case "UPDATE_TASK", "TOGGLE_STATUS" -> {
                if (entityId != null) {
                    try (PreparedStatement ps = con.prepareStatement(
                            "UPDATE tasks SET title = ?, description = ?, priority = ?, status = ?, category = ?, due_date = ?, mood_heart = ?, is_pinned = ? WHERE id = ? AND user_id = ?")) {
                        ps.setString(1, JsonUtil.asString(snap, "title", "Restored Task"));
                        ps.setString(2, JsonUtil.asString(snap, "description", ""));
                        ps.setString(3, TaskDao.normalizePriority(JsonUtil.asString(snap, "priority", "MEDIUM")));
                        ps.setString(4, TaskDao.normalizeStatus(JsonUtil.asString(snap, "status", "PENDING")));
                        ps.setString(5, JsonUtil.asString(snap, "category", "Personal"));
                        TaskDao.setNullableDate(ps, 6, JsonUtil.asString(snap, "dueDate", ""));
                        ps.setString(7, JsonUtil.asString(snap, "moodHeart", "sparkle"));
                        ps.setBoolean(8, JsonUtil.asBoolean(snap, "isPinned", false));
                        ps.setInt(9, entityId);
                        ps.setInt(10, userId);
                        ps.executeUpdate();
                    }
                }
            }
            case "DELETE_TASK" -> {
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO tasks (user_id, title, description, priority, status, category, due_date, mood_heart, is_pinned) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setInt(1, userId);
                    ps.setString(2, JsonUtil.asString(snap, "title", "Restored Task"));
                    ps.setString(3, JsonUtil.asString(snap, "description", ""));
                    ps.setString(4, TaskDao.normalizePriority(JsonUtil.asString(snap, "priority", "MEDIUM")));
                    ps.setString(5, TaskDao.normalizeStatus(JsonUtil.asString(snap, "status", "PENDING")));
                    ps.setString(6, JsonUtil.asString(snap, "category", "Personal"));
                    TaskDao.setNullableDate(ps, 7, JsonUtil.asString(snap, "dueDate", ""));
                    ps.setString(8, JsonUtil.asString(snap, "moodHeart", "sparkle"));
                    ps.setBoolean(9, JsonUtil.asBoolean(snap, "isPinned", false));
                    ps.executeUpdate();
                }
            }
            default -> {
            }
        }
    }

    private void undoVaultAction(Connection con, int userId, String actionType, Integer entityId, Map<String, Object> snap)
            throws SQLException {
        switch (actionType) {
            case "CREATE_VAULT" -> {
                if (entityId != null) {
                    try (PreparedStatement ps = con.prepareStatement("DELETE FROM creative_vault WHERE id = ? AND user_id = ?")) {
                        ps.setInt(1, entityId);
                        ps.setInt(2, userId);
                        ps.executeUpdate();
                    }
                }
            }
            case "DELETE_VAULT" -> {
                Integer taskId = JsonUtil.asInt(snap, "taskId", null);
                Integer validTaskId = VaultDao.verifyTaskOwnership(con, userId, taskId);
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO creative_vault (user_id, task_id, item_type, title, text_content, media_data, color_tag, is_favorite) VALUES (?, ?, ?, ?, ?, ?, ?, ?)")) {
                    ps.setInt(1, userId);
                    if (validTaskId == null) {
                        ps.setNull(2, Types.INTEGER);
                    } else {
                        ps.setInt(2, validTaskId);
                    }
                    ps.setString(3, JsonUtil.asString(snap, "itemType", "TEXT"));
                    ps.setString(4, JsonUtil.asString(snap, "title", "Restored Item"));
                    ps.setString(5, JsonUtil.asString(snap, "textContent", null));
                    ps.setString(6, JsonUtil.asString(snap, "mediaData", null));
                    ps.setString(7, JsonUtil.asString(snap, "colorTag", "#ffe4ec"));
                    ps.setBoolean(8, JsonUtil.asBoolean(snap, "isFavorite", false));
                    ps.executeUpdate();
                }
            }
            default -> {
            }
        }
    }
}
