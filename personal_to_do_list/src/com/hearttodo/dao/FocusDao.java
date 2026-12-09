package com.hearttodo.dao;

import com.hearttodo.db.Database;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JDBC DAO for Pomodoro Heart Focus Timer sessions and dashboard progress summaries.
 */
public final class FocusDao {

    public void recordSession(int userId, Integer taskId, int minutes) throws SQLException {
        try (Connection con = Database.getConnection()) {
            Integer validTaskId = VaultDao.verifyTaskOwnership(con, userId, taskId);
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO focus_sessions (user_id, task_id, minutes) VALUES (?, ?, ?)")) {
                ps.setInt(1, userId);
                if (validTaskId == null) {
                    ps.setNull(2, Types.INTEGER);
                } else {
                    ps.setInt(2, validTaskId);
                }
                ps.setInt(3, Math.max(1, Math.min(180, minutes)));
                ps.executeUpdate();
            }
        }
    }

    public Map<String, Object> getDashboardStats(int userId) throws SQLException {
        Map<String, Object> stats = new LinkedHashMap<>();
        try (Connection con = Database.getConnection()) {
            try (PreparedStatement ps = con.prepareStatement(
                    """
                    SELECT
                      COUNT(*) AS total_tasks,
                      SUM(CASE WHEN status = 'COMPLETED' THEN 1 ELSE 0 END) AS completed_tasks,
                      SUM(CASE WHEN status != 'COMPLETED' AND priority = 'HIGH' THEN 1 ELSE 0 END) AS high_open,
                      SUM(CASE WHEN status != 'COMPLETED' AND priority = 'MEDIUM' THEN 1 ELSE 0 END) AS medium_open,
                      SUM(CASE WHEN status != 'COMPLETED' AND priority = 'LOW' THEN 1 ELSE 0 END) AS low_open,
                      SUM(CASE WHEN status = 'COMPLETED' AND DATE(updated_at) = CURDATE() THEN 1 ELSE 0 END) AS completed_today
                    FROM tasks WHERE user_id = ?
                    """)) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.put("totalTasks", rs.getInt("total_tasks"));
                        stats.put("completedTasks", rs.getInt("completed_tasks"));
                        stats.put("highOpen", rs.getInt("high_open"));
                        stats.put("mediumOpen", rs.getInt("medium_open"));
                        stats.put("lowOpen", rs.getInt("low_open"));
                        stats.put("completedToday", rs.getInt("completed_today"));
                    }
                }
            }

            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT COUNT(*) AS cnt, COALESCE(SUM(minutes), 0) AS mins FROM focus_sessions WHERE user_id = ?")) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.put("focusCount", rs.getInt("cnt"));
                        stats.put("focusMinutes", rs.getInt("mins"));
                    }
                }
            }

            try (PreparedStatement ps = con.prepareStatement(
                    """
                    SELECT
                      SUM(CASE WHEN item_type = 'TEXT' THEN 1 ELSE 0 END) AS texts,
                      SUM(CASE WHEN item_type = 'IMAGE' THEN 1 ELSE 0 END) AS images,
                      SUM(CASE WHEN item_type = 'DRAWING' THEN 1 ELSE 0 END) AS drawings
                    FROM creative_vault WHERE user_id = ?
                    """)) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.put("vaultTexts", rs.getInt("texts"));
                        stats.put("vaultImages", rs.getInt("images"));
                        stats.put("vaultDrawings", rs.getInt("drawings"));
                    }
                }
            }

            try (PreparedStatement ps = con.prepareStatement(
                    "SELECT COUNT(*) AS active_undos FROM undo_history WHERE user_id = ? AND is_undone = 0")) {
                ps.setInt(1, userId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.put("activeUndos", rs.getInt("active_undos"));
                    }
                }
            }
        }
        return stats;
    }
}
