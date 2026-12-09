package com.hearttodo.db;

import com.hearttodo.config.DbConfig;
import com.hearttodo.util.JsonUtil;
import com.hearttodo.util.SecurityUtil;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Manages MySQL JDBC connections, automatic schema creation, and starter demo data seeding.
 */
public final class Database {
    private static final DbConfig CONFIG = DbConfig.load();

    static {
        try {
            Class.forName("com.mysql.cj.jdbc.Driver");
        } catch (ClassNotFoundException e) {
            throw new IllegalStateException("MySQL JDBC Driver not found on classpath", e);
        }
    }

    private Database() {}

    public static DbConfig getConfig() {
        return CONFIG;
    }

    public static Connection getConnection() throws SQLException {
        return DriverManager.getConnection(CONFIG.getDbJdbcUrl(), CONFIG.getUser(), CONFIG.getPassword());
    }

    public static void initialize() throws SQLException {
        try (Connection baseCon = DriverManager.getConnection(
                CONFIG.getBaseJdbcUrl(), CONFIG.getUser(), CONFIG.getPassword());
             Statement stmt = baseCon.createStatement()) {
            stmt.executeUpdate(
                    "CREATE DATABASE IF NOT EXISTS `" + CONFIG.getDbName()
                            + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
        }

        try (Connection con = getConnection(); Statement stmt = con.createStatement()) {
            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS users (
                  id INT AUTO_INCREMENT PRIMARY KEY,
                  username VARCHAR(60) NOT NULL UNIQUE,
                  display_name VARCHAR(100) NOT NULL,
                  password_hash VARCHAR(200) NOT NULL,
                  avatar_id VARCHAR(40) NOT NULL DEFAULT 'heart-bunny',
                  theme_accent VARCHAR(40) NOT NULL DEFAULT 'rose-blush',
                  daily_goal INT NOT NULL DEFAULT 5,
                  affirmation VARCHAR(255) NOT NULL DEFAULT 'Every tiny step blooms into something lovely.',
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS sessions (
                  token VARCHAR(128) PRIMARY KEY,
                  user_id INT NOT NULL,
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  CONSTRAINT fk_sessions_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS tasks (
                  id INT AUTO_INCREMENT PRIMARY KEY,
                  user_id INT NOT NULL,
                  title VARCHAR(200) NOT NULL,
                  description TEXT,
                  priority ENUM('HIGH', 'MEDIUM', 'LOW') NOT NULL DEFAULT 'MEDIUM',
                  status ENUM('PENDING', 'IN_PROGRESS', 'COMPLETED') NOT NULL DEFAULT 'PENDING',
                  category VARCHAR(50) NOT NULL DEFAULT 'Personal',
                  due_date DATE NULL,
                  mood_heart VARCHAR(30) NOT NULL DEFAULT 'sparkle',
                  is_pinned TINYINT(1) NOT NULL DEFAULT 0,
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  updated_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
                  CONSTRAINT fk_tasks_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS creative_vault (
                  id INT AUTO_INCREMENT PRIMARY KEY,
                  user_id INT NOT NULL,
                  task_id INT NULL,
                  item_type ENUM('TEXT', 'IMAGE', 'DRAWING') NOT NULL,
                  title VARCHAR(160) NOT NULL,
                  text_content LONGTEXT NULL,
                  media_data LONGTEXT NULL,
                  color_tag VARCHAR(30) NOT NULL DEFAULT '#ffe4ec',
                  is_favorite TINYINT(1) NOT NULL DEFAULT 0,
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  CONSTRAINT fk_vault_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
                  CONSTRAINT fk_vault_task FOREIGN KEY (task_id) REFERENCES tasks(id) ON DELETE SET NULL
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS undo_history (
                  id INT AUTO_INCREMENT PRIMARY KEY,
                  user_id INT NOT NULL,
                  action_type VARCHAR(40) NOT NULL,
                  entity_type VARCHAR(20) NOT NULL,
                  entity_id INT NULL,
                  summary VARCHAR(255) NOT NULL,
                  snapshot_json LONGTEXT NOT NULL,
                  is_undone TINYINT(1) NOT NULL DEFAULT 0,
                  created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  CONSTRAINT fk_undo_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);

            stmt.executeUpdate("""
                CREATE TABLE IF NOT EXISTS focus_sessions (
                  id INT AUTO_INCREMENT PRIMARY KEY,
                  user_id INT NOT NULL,
                  task_id INT NULL,
                  minutes INT NOT NULL DEFAULT 25,
                  completed_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
                  CONSTRAINT fk_focus_user FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE,
                  CONSTRAINT fk_focus_task FOREIGN KEY (task_id) REFERENCES tasks(id) ON DELETE SET NULL
                ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4
                """);
        }

        seedDemoDataIfEmpty();
    }

    private static void seedDemoDataIfEmpty() throws SQLException {
        try (Connection con = getConnection()) {
            try (PreparedStatement check = con.prepareStatement("SELECT COUNT(*) FROM users");
                 ResultSet rs = check.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return;
                }
            }

            con.setAutoCommit(false);
            try {
                int userId;
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO users (username, display_name, password_hash, avatar_id, theme_accent, daily_goal, affirmation) VALUES (?, ?, ?, ?, ?, ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
                    ps.setString(1, "blossom");
                    ps.setString(2, "Blossom Rose");
                    ps.setString(3, SecurityUtil.hashPassword("sweet123"));
                    ps.setString(4, "heart-bunny");
                    ps.setString(5, "rose-blush");
                    ps.setInt(6, 5);
                    ps.setString(7, "Every tiny step blooms into something lovely.");
                    ps.executeUpdate();
                    try (ResultSet keys = ps.getGeneratedKeys()) {
                        keys.next();
                        userId = keys.getInt(1);
                    }
                }

                int firstTaskId = insertDemoTask(con, userId,
                        "Finish JDBC & MySQL Project Presentation",
                        "Review schema slides, test undo history demo, and add pink heart screenshots.",
                        "HIGH", "IN_PROGRESS", "Study", java.time.LocalDate.now().toString(), "sparkle", true);

                insertDemoTask(con, userId,
                        "Design Cozy Weekend Reading Corner",
                        "Hang fairy lights, pick two romance novels, and brew strawberry matcha.",
                        "MEDIUM", "PENDING", "Personal", java.time.LocalDate.now().plusDays(1).toString(), "cozy", false);

                insertDemoTask(con, userId,
                        "Buy Fresh Peonies & Pastel Sticky Notes",
                        "Stop by the flower stand on the way home.",
                        "LOW", "PENDING", "Shopping", java.time.LocalDate.now().plusDays(2).toString(), "bloom", false);

                insertDemoTask(con, userId,
                        "Morning Gratitude & Hydration Check",
                        "Drink 2 glasses of water and write 3 happy thoughts.",
                        "MEDIUM", "COMPLETED", "Self-Care", java.time.LocalDate.now().toString(), "sweet", false);

                // Seed a creative text note linked to the first task
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO creative_vault (user_id, task_id, item_type, title, text_content, color_tag, is_favorite) VALUES (?, ?, 'TEXT', ?, ?, ?, 1)")) {
                    ps.setInt(1, userId);
                    ps.setInt(2, firstTaskId);
                    ps.setString(3, "Sweet Project Checklist Note");
                    ps.setString(4, "Remember to highlight:\n1. Live MySQL JDBC transactions\n2. One-click Undo History restore\n3. Drawing studio & image attachments!");
                    ps.setString(5, "#ffe4ec");
                    ps.executeUpdate();
                }

                // Seed a starter heart-cloud SVG drawing saved as a data URL
                String svgDrawing = """
                    <svg xmlns="http://www.w3.org/2000/svg" width="480" height="300" viewBox="0 0 480 300">
                      <rect width="480" height="300" fill="#fff7fa"/>
                      <circle cx="90" cy="80" r="28" fill="#ffd6e5" opacity="0.7"/>
                      <circle cx="390" cy="220" r="36" fill="#ffc2d8" opacity="0.6"/>
                      <path d="M240 235 C240 235 135 168 135 108 C135 76 160 54 190 54 C212 54 230 68 240 86 C250 68 268 54 290 54 C320 54 345 76 345 108 C345 168 240 235 240 235 Z" fill="#ff7aa8" stroke="#d6336c" stroke-width="5"/>
                      <path d="M170 98 Q182 80 202 84" fill="none" stroke="#ffffff" stroke-width="6" stroke-linecap="round"/>
                      <text x="240" y="272" text-anchor="middle" font-family="sans-serif" font-size="18" font-weight="bold" fill="#b83260">You got this! ♥</text>
                    </svg>
                    """;
                String svgDataUrl = "data:image/svg+xml;base64,"
                        + Base64.getEncoder().encodeToString(svgDrawing.getBytes(StandardCharsets.UTF_8));
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO creative_vault (user_id, task_id, item_type, title, text_content, media_data, color_tag, is_favorite) VALUES (?, ?, 'DRAWING', ?, ?, ?, ?, 1)")) {
                    ps.setInt(1, userId);
                    ps.setInt(2, firstTaskId);
                    ps.setString(3, "Cheerful Heart Sketch");
                    ps.setString(4, "Starter doodle saved inside Creative Vault");
                    ps.setString(5, svgDataUrl);
                    ps.setString(6, "#ffd6e5");
                    ps.executeUpdate();
                }

                // Seed a sample undo history entry for the seeded task
                Map<String, Object> snap = new LinkedHashMap<>();
                snap.put("id", firstTaskId);
                snap.put("title", "Finish JDBC & MySQL Project Presentation");
                snap.put("priority", "HIGH");
                snap.put("status", "PENDING");
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO undo_history (user_id, action_type, entity_type, entity_id, summary, snapshot_json, is_undone) VALUES (?, 'CREATE_TASK', 'TASK', ?, ?, ?, 0)")) {
                    ps.setInt(1, userId);
                    ps.setInt(2, firstTaskId);
                    ps.setString(3, "Created task \"Finish JDBC & MySQL Project Presentation\"");
                    ps.setString(4, JsonUtil.stringify(snap));
                    ps.executeUpdate();
                }

                // Seed one focus session
                try (PreparedStatement ps = con.prepareStatement(
                        "INSERT INTO focus_sessions (user_id, task_id, minutes) VALUES (?, ?, 25)")) {
                    ps.setInt(1, userId);
                    ps.setInt(2, firstTaskId);
                    ps.executeUpdate();
                }

                con.commit();
            } catch (SQLException ex) {
                con.rollback();
                throw ex;
            }
        }
    }

    private static int insertDemoTask(Connection con, int userId, String title, String desc,
                                      String priority, String status, String category,
                                      String dueDate, String moodHeart, boolean pinned) throws SQLException {
        try (PreparedStatement ps = con.prepareStatement(
                "INSERT INTO tasks (user_id, title, description, priority, status, category, due_date, mood_heart, is_pinned) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, userId);
            ps.setString(2, title);
            ps.setString(3, desc);
            ps.setString(4, priority);
            ps.setString(5, status);
            ps.setString(6, category);
            ps.setDate(7, java.sql.Date.valueOf(dueDate));
            ps.setString(8, moodHeart);
            ps.setBoolean(9, pinned);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                keys.next();
                return keys.getInt(1);
            }
        }
    }
}
