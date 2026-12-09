package com.hearttodo.server;

import com.hearttodo.dao.FocusDao;
import com.hearttodo.dao.TaskDao;
import com.hearttodo.dao.UndoDao;
import com.hearttodo.dao.UserDao;
import com.hearttodo.dao.VaultDao;
import com.hearttodo.db.Database;
import com.hearttodo.util.JsonUtil;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;

/**
 * Embedded Java HTTP Server powering the Personal To-Do List web UI and MySQL JDBC API.
 */
public final class MainServer {
    private static final UserDao USER_DAO = new UserDao();
    private static final TaskDao TASK_DAO = new TaskDao();
    private static final VaultDao VAULT_DAO = new VaultDao();
    private static final UndoDao UNDO_DAO = new UndoDao();
    private static final FocusDao FOCUS_DAO = new FocusDao();
    private static final Path WEB_ROOT = Path.of("web").toAbsolutePath().normalize();

    public static void main(String[] args) throws Exception {
        Database.initialize();
        int port = Database.getConfig().getServerPort();

        HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
        server.setExecutor(Executors.newFixedThreadPool(12));

        server.createContext("/api/", MainServer::handleApi);
        server.createContext("/", MainServer::handleStatic);

        server.start();
        System.out.println("====================================================");
        System.out.println("  BlossomHeart To-Do List (JDBC + MySQL) is LIVE!");
        System.out.println("  Localhost URL : http://localhost:" + port);
        System.out.println("  Database      : " + Database.getConfig().getDbName());
        System.out.println("====================================================");
    }

    private static void handleApi(HttpExchange ex) throws IOException {
        addCorsHeaders(ex.getResponseHeaders());
        if ("OPTIONS".equalsIgnoreCase(ex.getRequestMethod())) {
            ex.sendResponseHeaders(204, -1);
            ex.close();
            return;
        }

        String path = ex.getRequestURI().getPath();
        String method = ex.getRequestMethod().toUpperCase();

        try {
            if ("/api/health".equals(path) && "GET".equals(method)) {
                try (Connection con = Database.getConnection()) {
                    sendJson(ex, 200, Map.of("status", "ok", "dbValid", con.isValid(2)));
                }
                return;
            }

            if ("/api/auth/register".equals(path) && "POST".equals(method)) {
                Map<String, Object> body = readJsonBody(ex);
                String username = JsonUtil.asString(body, "username", "");
                String password = JsonUtil.asString(body, "password", "");
                String displayName = JsonUtil.asString(body, "displayName", username);
                String avatarId = JsonUtil.asString(body, "avatarId", "heart-bunny");

                if (username.isBlank() || password.length() < 4) {
                    sendError(ex, 400, "Username is required and password must be at least 4 characters.");
                    return;
                }
                Map<String, Object> auth = USER_DAO.register(username, displayName, password, avatarId);
                if (auth == null) {
                    sendError(ex, 409, "That username is already taken. Try another sweet name!");
                    return;
                }
                sendJson(ex, 201, auth);
                return;
            }

            if ("/api/auth/login".equals(path) && "POST".equals(method)) {
                Map<String, Object> body = readJsonBody(ex);
                String username = JsonUtil.asString(body, "username", "");
                String password = JsonUtil.asString(body, "password", "");
                Map<String, Object> auth = USER_DAO.login(username, password);
                if (auth == null) {
                    sendError(ex, 401, "Invalid username or password.");
                    return;
                }
                sendJson(ex, 200, auth);
                return;
            }

            if ("/api/auth/demo".equals(path) && "POST".equals(method)) {
                sendJson(ex, 200, USER_DAO.loginDemo());
                return;
            }

            if ("/api/auth/logout".equals(path) && "POST".equals(method)) {
                USER_DAO.logout(extractToken(ex));
                sendJson(ex, 200, Map.of("loggedOut", true));
                return;
            }

            // Authenticated routes below
            Map<String, Object> user = USER_DAO.findByToken(extractToken(ex));
            if (user == null) {
                sendError(ex, 401, "Please sign in first.");
                return;
            }
            int userId = ((Number) user.get("id")).intValue();

            if ("/api/auth/me".equals(path) && "GET".equals(method)) {
                sendJson(ex, 200, Map.of("user", user));
                return;
            }

            if ("/api/auth/profile".equals(path) && "PUT".equals(method)) {
                Map<String, Object> body = readJsonBody(ex);
                String displayName = JsonUtil.asString(body, "displayName", String.valueOf(user.get("displayName")));
                String avatarId = JsonUtil.asString(body, "avatarId", String.valueOf(user.get("avatarId")));
                String themeAccent = JsonUtil.asString(body, "themeAccent", String.valueOf(user.get("themeAccent")));
                int dailyGoal = JsonUtil.asInt(body, "dailyGoal", ((Number) user.get("dailyGoal")).intValue());
                String affirmation = JsonUtil.asString(body, "affirmation", String.valueOf(user.get("affirmation")));
                Map<String, Object> updated = USER_DAO.updateProfile(userId, displayName, avatarId, themeAccent, dailyGoal, affirmation);
                sendJson(ex, 200, Map.of("user", updated));
                return;
            }

            if ("/api/dashboard".equals(path) && "GET".equals(method)) {
                Map<String, Object> payload = new LinkedHashMap<>();
                payload.put("user", user);
                payload.put("stats", FOCUS_DAO.getDashboardStats(userId));
                sendJson(ex, 200, payload);
                return;
            }

            // Tasks endpoints
            if ("/api/tasks".equals(path) && "GET".equals(method)) {
                sendJson(ex, 200, Map.of("tasks", TASK_DAO.listByUser(userId)));
                return;
            }

            if ("/api/tasks".equals(path) && "POST".equals(method)) {
                Map<String, Object> body = readJsonBody(ex);
                String title = JsonUtil.asString(body, "title", "");
                if (title.isBlank()) {
                    sendError(ex, 400, "Task title cannot be empty.");
                    return;
                }
                Map<String, Object> created = TASK_DAO.create(
                        userId,
                        title,
                        JsonUtil.asString(body, "description", ""),
                        JsonUtil.asString(body, "priority", "MEDIUM"),
                        JsonUtil.asString(body, "status", "PENDING"),
                        JsonUtil.asString(body, "category", "Personal"),
                        JsonUtil.asString(body, "dueDate", ""),
                        JsonUtil.asString(body, "moodHeart", "sparkle"),
                        JsonUtil.asBoolean(body, "isPinned", false));
                sendJson(ex, 201, Map.of("task", created));
                return;
            }

            if (path.startsWith("/api/tasks/")) {
                String rest = path.substring("/api/tasks/".length());
                if (rest.endsWith("/toggle") && "POST".equals(method)) {
                    int id = parseId(rest.substring(0, rest.length() - "/toggle".length()));
                    Map<String, Object> body = readJsonBody(ex);
                    String nextStatus = JsonUtil.asString(body, "status", "");
                    Map<String, Object> updated = TASK_DAO.toggleStatus(userId, id, nextStatus);
                    if (updated == null) sendError(ex, 404, "Task not found.");
                    else sendJson(ex, 200, Map.of("task", updated));
                    return;
                }
                if (rest.endsWith("/pin") && "POST".equals(method)) {
                    int id = parseId(rest.substring(0, rest.length() - "/pin".length()));
                    Map<String, Object> updated = TASK_DAO.togglePin(userId, id);
                    if (updated == null) sendError(ex, 404, "Task not found.");
                    else sendJson(ex, 200, Map.of("task", updated));
                    return;
                }
                int id = parseId(rest);
                if ("PUT".equals(method)) {
                    Map<String, Object> body = readJsonBody(ex);
                    String title = JsonUtil.asString(body, "title", "");
                    if (title.isBlank()) {
                        sendError(ex, 400, "Task title cannot be empty.");
                        return;
                    }
                    Map<String, Object> updated = TASK_DAO.update(
                            userId, id, title,
                            JsonUtil.asString(body, "description", ""),
                            JsonUtil.asString(body, "priority", "MEDIUM"),
                            JsonUtil.asString(body, "status", "PENDING"),
                            JsonUtil.asString(body, "category", "Personal"),
                            JsonUtil.asString(body, "dueDate", ""),
                            JsonUtil.asString(body, "moodHeart", "sparkle"),
                            JsonUtil.asBoolean(body, "isPinned", false));
                    if (updated == null) sendError(ex, 404, "Task not found.");
                    else sendJson(ex, 200, Map.of("task", updated));
                    return;
                }
                if ("DELETE".equals(method)) {
                    boolean deleted = TASK_DAO.delete(userId, id);
                    if (!deleted) sendError(ex, 404, "Task not found.");
                    else sendJson(ex, 200, Map.of("deleted", true));
                    return;
                }
            }

            // Creative Vault endpoints (Texts, Images, Drawings)
            if ("/api/vault".equals(path) && "GET".equals(method)) {
                Map<String, String> query = parseQuery(ex.getRequestURI().getRawQuery());
                String type = query.get("type");
                Integer taskId = null;
                if (query.containsKey("taskId") && !query.get("taskId").isBlank()) {
                    taskId = parseId(query.get("taskId"));
                }
                sendJson(ex, 200, Map.of("items", VAULT_DAO.listByUser(userId, type, taskId)));
                return;
            }

            if ("/api/vault".equals(path) && "POST".equals(method)) {
                Map<String, Object> body = readJsonBody(ex);
                String itemType = JsonUtil.asString(body, "itemType", "TEXT");
                String title = JsonUtil.asString(body, "title", "Sweet Creation");
                String textContent = JsonUtil.asString(body, "textContent", "");
                String mediaData = JsonUtil.asString(body, "mediaData", null);
                String colorTag = JsonUtil.asString(body, "colorTag", "#ffe4ec");
                Integer taskId = JsonUtil.asInt(body, "taskId", null);
                boolean isFavorite = JsonUtil.asBoolean(body, "isFavorite", false);

                Map<String, Object> created = VAULT_DAO.create(
                        userId, taskId, itemType, title, textContent, mediaData, colorTag, isFavorite);
                sendJson(ex, 201, Map.of("item", created));
                return;
            }

            if (path.startsWith("/api/vault/")) {
                String rest = path.substring("/api/vault/".length());
                if (rest.endsWith("/favorite") && "POST".equals(method)) {
                    int id = parseId(rest.substring(0, rest.length() - "/favorite".length()));
                    Map<String, Object> updated = VAULT_DAO.toggleFavorite(userId, id);
                    if (updated == null) sendError(ex, 404, "Item not found.");
                    else sendJson(ex, 200, Map.of("item", updated));
                    return;
                }
                int id = parseId(rest);
                if ("DELETE".equals(method)) {
                    boolean deleted = VAULT_DAO.delete(userId, id);
                    if (!deleted) sendError(ex, 404, "Item not found.");
                    else sendJson(ex, 200, Map.of("deleted", true));
                    return;
                }
            }

            // Undo History endpoints
            if ("/api/undo".equals(path) && "GET".equals(method)) {
                sendJson(ex, 200, Map.of("history", UNDO_DAO.listByUser(userId)));
                return;
            }
            if ("/api/undo/latest".equals(path) && "POST".equals(method)) {
                Map<String, Object> res = UNDO_DAO.undoLatest(userId);
                if (res == null) sendError(ex, 404, "Nothing left to undo!");
                else sendJson(ex, 200, res);
                return;
            }
            if ("/api/undo".equals(path) && "DELETE".equals(method)) {
                UNDO_DAO.clearHistory(userId);
                sendJson(ex, 200, Map.of("cleared", true));
                return;
            }
            if (path.startsWith("/api/undo/") && "POST".equals(method)) {
                int id = parseId(path.substring("/api/undo/".length()));
                Map<String, Object> res = UNDO_DAO.undoById(userId, id);
                if (res == null) sendError(ex, 404, "Undo record not found.");
                else sendJson(ex, 200, res);
                return;
            }

            // Focus Timer endpoint
            if ("/api/focus".equals(path) && "POST".equals(method)) {
                Map<String, Object> body = readJsonBody(ex);
                Integer taskId = JsonUtil.asInt(body, "taskId", null);
                int minutes = JsonUtil.asInt(body, "minutes", 25);
                FOCUS_DAO.recordSession(userId, taskId, minutes);
                sendJson(ex, 201, Map.of("recorded", true));
                return;
            }

            sendError(ex, 404, "API route not found: " + path);
        } catch (IllegalArgumentException e) {
            sendError(ex, 400, e.getMessage());
        } catch (SQLException e) {
            e.printStackTrace();
            sendError(ex, 500, "MySQL JDBC error: " + e.getMessage());
        } catch (Exception e) {
            e.printStackTrace();
            sendError(ex, 500, "Server error: " + e.getMessage());
        }
    }

    private static void handleStatic(HttpExchange ex) throws IOException {
        String rawPath = ex.getRequestURI().getPath();
        if ("/".equals(rawPath) || rawPath.isBlank()) {
            rawPath = "/index.html";
        }
        String cleanRel = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        Path target = WEB_ROOT.resolve(cleanRel).normalize();
        if (!target.startsWith(WEB_ROOT) || !Files.exists(target) || Files.isDirectory(target)) {
            target = WEB_ROOT.resolve("index.html");
        }
        byte[] bytes = Files.readAllBytes(target);
        Headers headers = ex.getResponseHeaders();
        headers.set("Content-Type", detectContentType(target.getFileName().toString()));
        headers.set("Cache-Control", "no-cache");
        ex.sendResponseHeaders(200, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }

    private static String detectContentType(String filename) {
        String lower = filename.toLowerCase();
        if (lower.endsWith(".html")) return "text/html; charset=UTF-8";
        if (lower.endsWith(".css")) return "text/css; charset=UTF-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=UTF-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".json")) return "application/json; charset=UTF-8";
        return "application/octet-stream";
    }

    private static Map<String, Object> readJsonBody(HttpExchange ex) throws IOException {
        try (InputStream is = ex.getRequestBody()) {
            String raw = new String(is.readAllBytes(), StandardCharsets.UTF_8);
            if (raw.isBlank()) return new LinkedHashMap<>();
            return JsonUtil.parseObject(raw);
        }
    }

    private static String extractToken(HttpExchange ex) {
        String auth = ex.getRequestHeaders().getFirst("Authorization");
        if (auth != null && auth.startsWith("Bearer ")) {
            return auth.substring(7).trim();
        }
        return ex.getRequestHeaders().getFirst("X-Auth-Token");
    }

    private static int parseId(String raw) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid numeric ID");
        }
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new LinkedHashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) return map;
        for (String pair : rawQuery.split("&")) {
            int idx = pair.indexOf('=');
            if (idx > 0) {
                String k = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8);
                String v = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8);
                map.put(k, v);
            }
        }
        return map;
    }

    private static void addCorsHeaders(Headers headers) {
        headers.set("Access-Control-Allow-Origin", "*");
        headers.set("Access-Control-Allow-Methods", "GET, POST, PUT, DELETE, OPTIONS");
        headers.set("Access-Control-Allow-Headers", "Content-Type, Authorization, X-Auth-Token");
    }

    private static void sendError(HttpExchange ex, int status, String message) throws IOException {
        sendJson(ex, status, Map.of("error", message));
    }

    private static void sendJson(HttpExchange ex, int status, Object payload) throws IOException {
        byte[] bytes = JsonUtil.stringify(payload).getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
        ex.sendResponseHeaders(status, bytes.length);
        try (OutputStream os = ex.getResponseBody()) {
            os.write(bytes);
        }
    }
}
