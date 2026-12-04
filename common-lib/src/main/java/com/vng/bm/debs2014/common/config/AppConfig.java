package com.vng.bm.debs2014.common.config;

/**
 * Environment-driven configuration helper.
 * Avoids hardcoded hosts, credentials, or local file paths.
 */
public final class AppConfig {

    private AppConfig() {
    }

    public static String get(String envKey, String sysPropKey, String defaultValue) {
        if (sysPropKey != null) {
            String prop = System.getProperty(sysPropKey);
            if (prop != null && !prop.isBlank()) {
                return prop.trim();
            }
        }
        String env = System.getenv(envKey);
        if (env != null && !env.isBlank()) {
            return env.trim();
        }
        return defaultValue;
    }

    public static String getRequired(String envKey) {
        String val = System.getenv(envKey);
        if (val == null || val.isBlank()) {
            throw new IllegalStateException("Missing required environment variable: " + envKey);
        }
        return val.trim();
    }

    public static int getInt(String envKey, String sysPropKey, int defaultValue) {
        String raw = get(envKey, sysPropKey, null);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        return Integer.parseInt(raw);
    }

    public static double getDouble(String envKey, String sysPropKey, double defaultValue) {
        String raw = get(envKey, sysPropKey, null);
        if (raw == null || raw.isBlank()) {
            return defaultValue;
        }
        return Double.parseDouble(raw);
    }

    public static String buildJdbcUrl() {
        String explicit = get("DB_URL", "db.url", null);
        if (explicit != null) {
            return explicit;
        }
        String host = get("DB_HOST", "db.host", "mysql");
        int port = getInt("DB_PORT", "db.port", 3306);
        String name = get("DB_NAME", "db.name", "smarthome_viethoang");
        return String.format(
                "jdbc:mysql://%s:%d/%s?serverTimezone=UTC&useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=utf8",
                host, port, name
        );
    }
}
