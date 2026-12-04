package com.vng.bm.debs2014.common.sql;

import com.vng.bm.debs2014.common.config.AppConfig;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.apache.log4j.Logger;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Pooled MySQL DAO configured strictly from environment variables with startup retry.
 */
public class SqlDao {

    private static final Logger LOG = Logger.getLogger(SqlDao.class);
    private final HikariDataSource dataSource;

    public SqlDao() {
        String url = AppConfig.buildJdbcUrl();
        String user = AppConfig.getRequired("DB_USER");
        String password = AppConfig.getRequired("DB_PASSWORD");

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        config.setDriverClassName("com.mysql.cj.jdbc.Driver");
        config.setMaximumPoolSize(20);
        config.setMinimumIdle(2);
        config.setConnectionTimeout(10000);
        config.setPoolName("smarthome-mysql-pool");

        this.dataSource = createWithRetry(config, url);
    }

    private HikariDataSource createWithRetry(HikariConfig config, String url) {
        int maxAttempts = 30;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                HikariDataSource ds = new HikariDataSource(config);
                try (Connection ignored = ds.getConnection()) {
                    LOG.info("Connected to MySQL: " + url);
                    return ds;
                }
            } catch (Exception e) {
                LOG.warn("Waiting for MySQL (attempt " + attempt + "/" + maxAttempts + "): " + e.getMessage());
                try {
                    Thread.sleep(2000L);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw new RuntimeException("Interrupted while waiting for MySQL", ie);
                }
            }
        }
        throw new RuntimeException("Could not connect to MySQL after " + maxAttempts + " attempts");
    }

    private void setParameters(PreparedStatement stmt, Object... params) throws SQLException {
        if (params != null) {
            for (int i = 0; i < params.length; i++) {
                stmt.setObject(i + 1, params[i]);
            }
        }
    }

    public Object executeScalar(String sql, Object... params) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            setParameters(stmt, params);
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getObject(1);
                }
            }
        } catch (Exception e) {
            LOG.error("executeScalar error: " + e.getMessage() + " | SQL: " + sql, e);
        }
        return null;
    }

    public int update(String sql, Object... params) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            setParameters(stmt, params);
            return stmt.executeUpdate();
        } catch (Exception e) {
            LOG.error("update error: " + e.getMessage() + " | SQL: " + sql, e);
            return -1;
        }
    }

    public long insert(String sql, boolean returnKey, Object... params) {
        try (Connection conn = dataSource.getConnection();
             PreparedStatement stmt = returnKey
                     ? conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)
                     : conn.prepareStatement(sql)) {
            setParameters(stmt, params);
            int affected = stmt.executeUpdate();
            if (returnKey) {
                try (ResultSet rs = stmt.getGeneratedKeys()) {
                    if (rs.next()) {
                        return rs.getLong(1);
                    }
                }
            }
            return affected;
        } catch (Exception e) {
            LOG.error("insert error: " + e.getMessage() + " | SQL: " + sql, e);
            return -1;
        }
    }

    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }
}
