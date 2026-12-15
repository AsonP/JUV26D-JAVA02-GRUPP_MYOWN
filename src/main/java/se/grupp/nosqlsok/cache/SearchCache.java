package se.grupp.nosqlsok.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import redis.clients.jedis.JedisPooled;
import redis.clients.jedis.params.ScanParams;
import redis.clients.jedis.resps.ScanResult;
import se.grupp.nosqlsok.ingest.Hasher;
import se.grupp.nosqlsok.search.SearchHit;

import java.util.List;
import java.util.Optional;

/**
 * Cache i Redis för sökresultat och frågevektorer.
 *
 * Nycklar:
 *   cache:search:<hash av frågan>   – fulltextresultat som JSON, TTL från .env
 *   cache:vsearch:<hash av frågan>  – vektorresultat som JSON, TTL från .env
 *   cache:hsearch:<hash av frågan>  – hybridresultat som JSON, TTL från .env
 *   cache:qvec:<hash av frågan>     – frågans embedding-vektor, TTL 24 timmar
 *
 * Frågan normaliseras innan den hashas, så "Kanaler " och "kanaler" delar cachepost.
 * Frågevektorn får längre livslängd eftersom den bara beror på frågan och modellen,
 * inte på vilka dokument som finns i databasen.
 */
public class SearchCache {

    private static final int VECTOR_TTL_SECONDS = 24 * 60 * 60;
    private static final TypeReference<List<SearchHit>> HIT_LIST = new TypeReference<>() {
    };

    private final JedisPooled redis;
    private final ObjectMapper json = new ObjectMapper();
    private final int resultTtlSeconds;

    public SearchCache(JedisPooled redis, int resultTtlSeconds) {
        this.redis = redis;
        this.resultTtlSeconds = resultTtlSeconds;
    }

    public Optional<List<SearchHit>> getResults(String type, String query) {
        String value = redis.get(resultKey(type, query));
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(json.readValue(value, HIT_LIST));
        } catch (JsonProcessingException e) {
            return Optional.empty();   // trasig cachepost behandlas som miss
        }
    }

    public void putResults(String type, String query, List<SearchHit> hits) {
        try {
            redis.setex(resultKey(type, query), resultTtlSeconds, json.writeValueAsString(hits));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kunde inte spara sökresultat som JSON", e);
        }
    }

    /** Antal sekunder tills cacheposten försvinner. */
    public long secondsLeft(String type, String query) {
        return redis.ttl(resultKey(type, query));
    }

    public Optional<float[]> getVector(String query) {
        String value = redis.get(vectorKey(query));
        if (value == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(json.readValue(value, float[].class));
        } catch (JsonProcessingException e) {
            return Optional.empty();
        }
    }

    public void putVector(String query, float[] vector) {
        try {
            redis.setex(vectorKey(query), VECTOR_TTL_SECONDS, json.writeValueAsString(vector));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kunde inte spara vektor som JSON", e);
        }
    }

    /**
     * Tar bort alla cachade sökresultat. Anropas efter import så att sökningar
     * inte visar gamla resultat. Frågevektorerna behålls eftersom de fortfarande stämmer.
     */
    public int clearResults() {
        int removed = 0;
        for (String pattern : List.of("cache:search:*", "cache:vsearch:*", "cache:hsearch:*")) {
            String cursor = ScanParams.SCAN_POINTER_START;
            ScanParams params = new ScanParams().match(pattern).count(100);
            do {
                ScanResult<String> page = redis.scan(cursor, params);
                for (String key : page.getResult()) {
                    removed += (int) redis.del(key);
                }
                cursor = page.getCursor();
            } while (!ScanParams.SCAN_POINTER_START.equals(cursor));
        }
        return removed;
    }

    private static String resultKey(String type, String query) {
        return "cache:" + type + ":" + Hasher.sha256(query);
    }

    private static String vectorKey(String query) {
        return "cache:qvec:" + Hasher.sha256(query);
    }
}
