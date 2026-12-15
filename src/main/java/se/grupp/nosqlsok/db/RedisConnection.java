package se.grupp.nosqlsok.db;

import redis.clients.jedis.DefaultJedisClientConfig;
import redis.clients.jedis.HostAndPort;
import redis.clients.jedis.JedisPooled;
import se.grupp.nosqlsok.config.AppConfig;

/**
 * Redis används bara för cache (med TTL), räknare (INCR) och sökhistorik.
 */
public class RedisConnection implements AutoCloseable {

    private final JedisPooled jedis;

    public RedisConnection(AppConfig config) {
        this(config, 0);
    }

    /**
     * Ansluter till en viss Redis-databas (0–15). Programmet använder databas 0
     * och integrationstesterna databas 1, så att testerna aldrig rör riktig data.
     */
    public RedisConnection(AppConfig config, int database) {
        this.jedis = new JedisPooled(new HostAndPort(config.redisHost(), config.redisPort()),
                DefaultJedisClientConfig.builder().database(database).build());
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
