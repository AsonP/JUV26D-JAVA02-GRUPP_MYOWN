package se.grupp.nosqlsok.cache;

import redis.clients.jedis.JedisPooled;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Sökhistorik som en Redis-lista. LPUSH lägger den senaste sökningen först
 * och LTRIM kapar listan så att den aldrig blir längre än MAX_ENTRIES.
 */
public class SearchHistory {

    private static final String KEY = "history";
    private static final int MAX_ENTRIES = 20;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final JedisPooled redis;

    public SearchHistory(JedisPooled redis) {
        this.redis = redis;
    }

    public void add(String type, String query) {
        redis.lpush(KEY, LocalDateTime.now().format(TIME) + "  " + type + ": " + query);
        redis.ltrim(KEY, 0, MAX_ENTRIES - 1);
    }

    public List<String> latest(int count) {
        return redis.lrange(KEY, 0, count - 1);
    }
}
