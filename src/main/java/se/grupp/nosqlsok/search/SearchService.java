package se.grupp.nosqlsok.search;

import redis.clients.jedis.JedisPooled;
import se.grupp.nosqlsok.cache.SearchCache;
import se.grupp.nosqlsok.cache.SearchHistory;
import se.grupp.nosqlsok.embedding.OllamaEmbeddingClient;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Samordnar en sökning: kolla cachen i Redis först, annars sök i MongoDB och spara
 * resultatet i cachen. Varje sökning loggas i historiken och räknas med INCR.
 */
public class SearchService {

    public static final int FULLTEXT_LIMIT = 5;
    public static final int VECTOR_LIMIT = 3;
    public static final int HYBRID_LIMIT = 3;

    private final FullTextSearch fullText;
    private final VectorSearch vectorSearch;
    private final HybridSearch hybridSearch;
    private final OllamaEmbeddingClient embeddings;
    private final SearchCache cache;
    private final SearchHistory history;
    private final JedisPooled redis;
    private final double vectorMinScore;

    public SearchService(FullTextSearch fullText, VectorSearch vectorSearch, OllamaEmbeddingClient embeddings,
                         SearchCache cache, SearchHistory history, JedisPooled redis, double vectorMinScore) {
        this.fullText = fullText;
        this.vectorSearch = vectorSearch;
        this.hybridSearch = new HybridSearch(fullText, vectorSearch);
        this.embeddings = embeddings;
        this.cache = cache;
        this.history = history;
        this.redis = redis;
        this.vectorMinScore = vectorMinScore;
    }

    public double vectorMinScore() {
        return vectorMinScore;
    }

    /** Tömmer cachade sökresultat och glömmer vektorindexet efter att samlingarna tagits bort. */
    public int reset() {
        vectorSearch.forgetIndex();
        return cache.clearResults();
    }

    /**
     * Resultatet av en sökning.
     *
     * @param fromCache       true om hela resultatet kom från Redis
     * @param secondsLeft     återstående TTL för cacheposten, eller -1 vid cachemiss
     * @param vectorFromCache true om frågevektorn kom från Redis i stället för Ollama
     */
    public record Outcome(List<SearchHit> hits, boolean fromCache, long millis,
                          long secondsLeft, boolean vectorFromCache) {
    }

    public Outcome fullText(String query) {
        long start = System.nanoTime();
        String normalized = normalize(query);
        record("search", normalized);

        Optional<List<SearchHit>> cached = cache.getResults("search", normalized);
        if (cached.isPresent()) {
            redis.incr("stats:cache_hits");
            return new Outcome(cached.get(), true, elapsed(start), cache.secondsLeft("search", normalized), false);
        }
        redis.incr("stats:cache_misses");

        List<SearchHit> hits = fullText.search(normalized, FULLTEXT_LIMIT);
        cache.putResults("search", normalized, hits);
        return new Outcome(hits, false, elapsed(start), -1, false);
    }

    public Outcome vector(String query) throws IOException, InterruptedException {
        long start = System.nanoTime();
        String normalized = normalize(query);
        record("vsearch", normalized);

        Optional<List<SearchHit>> cached = cache.getResults("vsearch", normalized);
        if (cached.isPresent()) {
            redis.incr("stats:cache_hits");
            return new Outcome(cached.get(), true, elapsed(start), cache.secondsLeft("vsearch", normalized), true);
        }
        redis.incr("stats:cache_misses");

        QueryVector queryVector = queryVector(normalized);

        // Vektorsökning hittar alltid de närmaste texterna, även när inget egentligen passar.
        // Tröskelvärdet filtrerar bort träffar med för låg likhet.
        List<SearchHit> hits = vectorSearch.search(queryVector.values(), VECTOR_LIMIT).stream()
                .filter(hit -> hit.score() >= vectorMinScore)
                .toList();
        cache.putResults("vsearch", normalized, hits);
        return new Outcome(hits, false, elapsed(start), -1, queryVector.fromCache());
    }

    /**
     * Hybridsökning: fulltext och vektorsökning slås ihop efter placering (se HybridSearch).
     * Tröskelvärdet används inte här, eftersom ordningen avgörs av båda sökningarna tillsammans.
     */
    public Outcome hybrid(String query) throws IOException, InterruptedException {
        long start = System.nanoTime();
        String normalized = normalize(query);
        record("hsearch", normalized);

        Optional<List<SearchHit>> cached = cache.getResults("hsearch", normalized);
        if (cached.isPresent()) {
            redis.incr("stats:cache_hits");
            return new Outcome(cached.get(), true, elapsed(start), cache.secondsLeft("hsearch", normalized), true);
        }
        redis.incr("stats:cache_misses");

        QueryVector queryVector = queryVector(normalized);
        List<SearchHit> hits = hybridSearch.search(normalized, queryVector.values(), HYBRID_LIMIT);
        cache.putResults("hsearch", normalized, hits);
        return new Outcome(hits, false, elapsed(start), -1, queryVector.fromCache());
    }

    private record QueryVector(float[] values, boolean fromCache) {
    }

    /** Hämtar frågans vektor från Redis, eller från Ollama om den inte finns cachad. */
    private QueryVector queryVector(String normalized) throws IOException, InterruptedException {
        Optional<float[]> cached = cache.getVector(normalized);
        if (cached.isPresent()) {
            return new QueryVector(cached.get(), true);
        }
        float[] vector = embeddings.embed(normalized);
        cache.putVector(normalized, vector);
        return new QueryVector(vector, false);
    }

    private void record(String type, String query) {
        history.add(type, query);
        redis.incr("stats:" + type + "_count");
    }

    /**
     * Normaliserar frågan så att små skillnader inte ger olika cacheposter:
     * "Var kan man se norrsken? " och "var kan man se norrsken" blir samma fråga.
     */
    static String normalize(String query) {
        return query.strip()
                .replaceAll("[?!.,;:]+$", "")
                .replaceAll("\\s+", " ")
                .strip()
                .toLowerCase(Locale.ROOT);
    }

    private static long elapsed(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}
