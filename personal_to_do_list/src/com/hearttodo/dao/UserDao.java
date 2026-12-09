package com.hearttodo.dao;

import com.hearttodo.db.Database;
import com.hearttodo.util.SecurityUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JDBC DAO for user registration, authentication, sessions, and profile customization.
 */
public final class UserDao {

    public Map<String, Object> register(String username, String displayName, String password, String avatarId) throws SQLException {
        String cleanUser = username.trim().toLowerCase();
        String cleanDisplay = (displayName == null || displayName.isBlank()) ? username.trim() : displayName.trim();
        String avatar = (avatarId == null || avatarId.isBlank()) ? "heart-bunny" : avatarId.trim();
        String hash = SecurityUtil.hashPassword(password);

        try (Connection con = Database.getConnection()) {
            try (PreparedStatement check = con.prepareStatement("SELECT id FROM users WHERE username = ?")) {
                check.setString(1, cleanUser);
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next()) {
                        return null;
                    }
                }
            }

            int userId;
            try (PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO users (username, display_name, password_hash, avatar_id) VALUES (?, ?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS)) {
                ps.setString(1, cleanUser);
                ps.setString(2, cleanDisplay);
                ps.setString(3, hash);
                ps.setString(4, avatar);
                ps.executeUpdate();
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    keys.next();
                    userId = keys.getInt(1);
                }
            }

            String token = createSession(con, userId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("token", token);
            result.put("user", findById(con, userId));
            return result;
        }
    }

    public Map<String, Object> login(String username, String password) throws SQLException {
        String cleanUser = username.trim().toLowerCase();
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement(
                     "SELECT id, password_hash FROM users WHERE username = ?")) {
            ps.setString(1, cleanUser);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                int userId = rs.getInt("id");
                String hash = rs.getString("password_hash");
                if (!SecurityUtil.verifyPassword(password, hash)) {
                    return null;
                }
                String token = createSession(con, userId);
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("token", token);
                result.put("user", findById(con, userId));
                return result;
            }
        }
    }

    public Map<String, Object> loginDemo() throws SQLException {
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement("SELECT id FROM users WHERE username = 'blossom' LIMIT 1");
             ResultSet rs = ps.executeQuery()) {
            if (!rs.next()) {
                return register("blossom", "Blossom Rose", "sweet123", "heart-bunny");
            }
            int userId = rs.getInt("id");
            String token = createSession(con, userId);
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("token", token);
            result.put("user", findById(con, userId));
            return result;
        }
    }

    public Map<String, Object> findByToken(String token) throws SQLException {
        if (token == null || token.isBlank()) return null;
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement(
                     "SELECT u.id, u.username, u.display_name, u.avatar_id, u.theme_accent, u.daily_goal, u.affirmation, u.created_at "
                             + "FROM sessions s JOIN users u ON s.user_id = u.id WHERE s.token = ?")) {
            ps.setString(1, token);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return mapUser(rs);
            }
        }
    }

    public void logout(String token) throws SQLException {
        if (token == null || token.isBlank()) return;
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement("DELETE FROM sessions WHERE token = ?")) {
            ps.setString(1, token);
            ps.executeUpdate();
        }
    }

    public Map<String, Object> updateProfile(int userId, String displayName, String avatarId,
                                             String themeAccent, int dailyGoal, String affirmation) throws SQLException {
        try (Connection con = Database.getConnection();
             PreparedStatement ps = con.prepareStatement(
                     "UPDATE users SET display_name = ?, avatar_id = ?, theme_accent = ?, daily_goal = ?, affirmation = ? WHERE id = ?")) {
            ps.setString(1, displayName);
            ps.setString(2, avatarId);
            ps.setString(3, themeAccent);
            ps.setInt(4, Math.max(1, Math.min(30, dailyGoal)));
            ps.setString(5, affirmation);
            ps.setInt(6, userId);
            ps.executeUpdate();
            return findById(con, userId);
        }
    }

    private String createSession(Connection con, int userId) throws SQLException {
        String token = SecurityUtil.generateToken();
        try (PreparedStatement ps = con.prepareStatement("INSERT INTO sessions (token, user_id) VALUES (?, ?)")) {
            ps.setString(1, token);
            ps.setInt(2, userId);
            ps.executeUpdate();
        }
        return token;
    }

    private Map<String, Object> findById(Connection con, int userId) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "SELECT id, username, display_name, avatar_id, theme_accent, daily_goal, affirmation, created_at FROM users WHERE id = ?")) {
            ps.setInt(1, userId);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) return null;
                return mapUser(rs);
            }
        }
    }

    private Map<String, Object> mapUser(ResultSet rs) throws SQLException {
        Map<String, Object> u = new LinkedHashMap<>();
        u.put("id", rs.getInt("id"));
        u.put("username", rs.getString("username"));
        u.put("displayName", rs.getString("display_name"));
        u.put("avatarId", rs.getString("avatar_id"));
        u.put("themeAccent", rs.getString("theme_accent"));
        u.put("dailyGoal", rs.getInt("daily_goal"));
        u.put("affirmation", rs.getString("affirmation"));
        u.put("createdAt", rs.getTimestamp("created_at").toString());
        return u;
    }
}
