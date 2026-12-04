package com.vng.bm.debs2014.common.redis;

import com.vng.bm.debs2014.common.config.AppConfig;
import org.apache.log4j.Logger;
import redis.clients.jedis.Jedis;
import redis.clients.jedis.JedisPool;
import redis.clients.jedis.JedisPoolConfig;

/**
 * Thread-safe Redis pool configured via REDIS_HOST and REDIS_PORT with startup retry.
 */
public class RedisClient {

    private static final Logger LOG = Logger.getLogger(RedisClient.class);
    private final JedisPool jedisPool;

    public RedisClient() {
        String host = AppConfig.get("REDIS_HOST", "redis.host", "redis");
        int port = AppConfig.getInt("REDIS_PORT", "redis.port", 6379);

        JedisPoolConfig poolConfig = new JedisPoolConfig();
        poolConfig.setMaxTotal(64);
        poolConfig.setMaxIdle(16);
        poolConfig.setTestOnBorrow(true);

        this.jedisPool = new JedisPool(poolConfig, host, port, 5000);
        waitUntilReady(host, port);
    }

    private void waitUntilReady(String host, int port) {
        int maxAttempts = 30;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try (Jedis jedis = jedisPool.getResource()) {
                if ("PONG".equalsIgnoreCase(jedis.ping())) {
                    LOG.info("Connected to Redis at " + host + ":" + port);
                    return;
                }
            } catch (Exception e) {
                LOG.warn("Waiting for Redis at " + host + ":" + port + " (attempt " + attempt + "/" + maxAttempts + "): " + e.getMessage());
            }
            try {
                Thread.sleep(2000L);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                throw new RuntimeException("Interrupted while connecting to Redis", ie);
            }
        }
        throw new RuntimeException("Could not connect to Redis at " + host + ":" + port + " after " + maxAttempts + " attempts");
    }

    public Jedis getResource() {
        return jedisPool.getResource();
    }
}
