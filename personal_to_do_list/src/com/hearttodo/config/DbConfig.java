package com.hearttodo.config;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * Loads database and HTTP server configuration from db.properties with safe local defaults.
 */
public final class DbConfig {
    private final String host;
    private final String port;
    private final String dbName;
    private final String user;
    private final String password;
    private final int serverPort;

    private DbConfig(String host, String port, String dbName, String user, String password, int serverPort) {
        this.host = host;
        this.port = port;
        this.dbName = dbName;
        this.user = user;
        this.password = password;
        this.serverPort = serverPort;
    }

    public static DbConfig load() {
        Properties props = new Properties();
        Path propPath = Path.of("db.properties");
        if (Files.exists(propPath)) {
            try (FileInputStream fis = new FileInputStream(propPath.toFile())) {
                props.load(fis);
            } catch (IOException ignored) {
            }
        }
        String host = props.getProperty("db.host", "localhost").trim();
        String port = props.getProperty("db.port", "3306").trim();
        String dbName = props.getProperty("db.name", "personal_todo_db").trim();
        String user = props.getProperty("db.user", "root").trim();
        String password = props.getProperty("db.password", "12345");
        int serverPort = 8080;
        try {
            serverPort = Integer.parseInt(props.getProperty("server.port", "8080").trim());
        } catch (NumberFormatException ignored) {
        }
        return new DbConfig(host, port, dbName, user, password, serverPort);
    }

    public String getBaseJdbcUrl() {
        return "jdbc:mysql://" + host + ":" + port
                + "/?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8";
    }

    public String getDbJdbcUrl() {
        return "jdbc:mysql://" + host + ":" + port + "/" + dbName
                + "?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC&characterEncoding=UTF-8";
    }

    public String getDbName() { return dbName; }
    public String getUser() { return user; }
    public String getPassword() { return password; }
    public int getServerPort() { return serverPort; }
}
