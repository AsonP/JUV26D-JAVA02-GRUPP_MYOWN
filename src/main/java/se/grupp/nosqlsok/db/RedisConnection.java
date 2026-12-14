package se.grupp.nosqlsok.db;

import redis.clients.jedis.JedisPooled;
import se.grupp.nosqlsok.config.AppConfig;

/**
 * Redis används bara för cache (med TTL), räknare (INCR) och sökhistorik.
 */
public class RedisConnection implements AutoCloseable {

    private final JedisPooled jedis;

    public RedisConnection(AppConfig config) {
        this.jedis = new JedisPooled(config.redisHost(), config.redisPort());
    }

    public JedisPooled client() {
        return jedis;
    }

    public String ping() {
        return jedis.ping();
    }

    @Override
    public void close() {
        jedis.close();
    }
}
