package se.grupp.nosqlsok.cache;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import se.grupp.nosqlsok.search.SearchHit;

import java.util.List;
import java.util.Optional;

/**
 * Cache för sökresultat och frågevektorer, se RedisKeys för nyckelnamnen.
 *
 * Sökresultat får den livslängd som anges i .env (CACHE_TTL_SECONDS). Frågevektorer
 * sparas i 24 timmar, eftersom de bara beror på frågan och modellen, inte på vilka
 * dokument som finns i databasen. Resultaten sparas som JSON och inte som färdig
 * text, så att utskriften kan ändras utan att cachen blir fel.
 */
public class SearchCache {

    public static final int VECTOR_TTL_SECONDS = 24 * 60 * 60;
    public static final List<String> SEARCH_TYPES = List.of("search", "vsearch", "hsearch");

    private static final TypeReference<List<SearchHit>> HIT_LIST = new TypeReference<>() {
    };

    private final KeyValueStore store;
    private final ObjectMapper json = new ObjectMapper();
    private final int resultTtlSeconds;

    public SearchCache(KeyValueStore store, int resultTtlSeconds) {
        this.store = store;
        this.resultTtlSeconds = resultTtlSeconds;
    }

    public int resultTtlSeconds() {
        return resultTtlSeconds;
    }

    public Optional<List<SearchHit>> getResults(String type, String query) {
        String value = store.get(RedisKeys.result(type, query));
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
        store.setWithTtl(RedisKeys.result(type, query), toJson(hits), resultTtlSeconds);
    }

    /** Antal sekunder tills cacheposten försvinner. */
    public long secondsLeft(String type, String query) {
        return store.secondsLeft(RedisKeys.result(type, query));
    }

    public Optional<float[]> getVector(String query) {
        String value = store.get(RedisKeys.queryVector(query));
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
        store.setWithTtl(RedisKeys.queryVector(query), toJson(vector), VECTOR_TTL_SECONDS);
    }

    /**
     * Tar bort alla cachade sökresultat. Anropas efter import så att sökningar
     * inte visar gamla resultat. Frågevektorerna behålls eftersom de fortfarande stämmer.
     */
    public int clearResults() {
        return store.deleteMatching(RedisKeys.ALL_RESULTS);
    }

    /** Tar bort både sökresultat och frågevektorer, används av kommandot "cache clear". */
    public int clearAll() {
        return clearResults() + store.deleteMatching(RedisKeys.ALL_QUERY_VECTORS);
    }

    /** Översikt över vad som ligger i cachen just nu. */
    public CacheInfo info() {
        int search = store.countMatching(RedisKeys.resultsOfType("search"));
        int vsearch = store.countMatching(RedisKeys.resultsOfType("vsearch"));
        int hsearch = store.countMatching(RedisKeys.resultsOfType("hsearch"));
        int vectors = store.countMatching(RedisKeys.ALL_QUERY_VECTORS);
        long hits = counter(RedisKeys.STAT_CACHE_HITS);
        long misses = counter(RedisKeys.STAT_CACHE_MISSES);
        return new CacheInfo(search, vsearch, hsearch, vectors, resultTtlSeconds, VECTOR_TTL_SECONDS, hits, misses);
    }

    private long counter(String key) {
        String value = store.get(key);
        return value == null ? 0 : Long.parseLong(value);
    }

    private String toJson(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Kunde inte göra om sökresultat till JSON", e);
        }
    }

    /** Innehållet i cachen, för kommandot "cache". */
    public record CacheInfo(int fullTextResults, int vectorResults, int hybridResults, int queryVectors,
                            int resultTtlSeconds, int vectorTtlSeconds, long hits, long misses) {

        public int totalResults() {
            return fullTextResults + vectorResults + hybridResults;
        }

        /** Andel cacheträffar i procent, eller -1 om inga sökningar gjorts. */
        public long hitRatePercent() {
            long total = hits + misses;
            return total == 0 ? -1 : Math.round(100.0 * hits / total);
        }
    }
}
