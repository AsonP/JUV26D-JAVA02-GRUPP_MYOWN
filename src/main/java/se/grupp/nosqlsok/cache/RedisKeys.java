package se.grupp.nosqlsok.cache;

import se.grupp.nosqlsok.ingest.Hasher;

/**
 * Alla nyckelnamn i Redis, samlade på ett ställe.
 *
 * Alla nycklar börjar med "nosqlsok:", så att de inte krockar med andra program
 * som använder samma Redis-server, och så att de är lätta att hitta och ta bort.
 *
 *   nosqlsok:cache:search:<hash>   fulltextresultat (JSON, TTL)
 *   nosqlsok:cache:vsearch:<hash>  vektorresultat (JSON, TTL)
 *   nosqlsok:cache:hsearch:<hash>  hybridresultat (JSON, TTL)
 *   nosqlsok:qvec:<hash>           frågans vektor (JSON, TTL 24 h)
 *   nosqlsok:history               de senaste sökningarna (lista)
 *   nosqlsok:stats:<namn>          räknare (INCR)
 *
 * <hash> är SHA-256 av den normaliserade frågan, så att nycklarna får samma längd
 * oavsett hur lång frågan är.
 */
public final class RedisKeys {

    public static final String PREFIX = "nosqlsok:";

    public static final String HISTORY = PREFIX + "history";
    public static final String ALL_RESULTS = PREFIX + "cache:*";
    public static final String ALL_QUERY_VECTORS = PREFIX + "qvec:*";

    public static final String STAT_DOCUMENTS_IMPORTED = stat("documents_imported");
    public static final String STAT_CHUNKS_IMPORTED = stat("chunks_imported");
    public static final String STAT_CACHE_HITS = stat("cache_hits");
    public static final String STAT_CACHE_MISSES = stat("cache_misses");

    private RedisKeys() {
    }

    /** Nyckel för ett cachat sökresultat. type är "search", "vsearch" eller "hsearch". */
    public static String result(String type, String query) {
        return PREFIX + "cache:" + type + ":" + Hasher.sha256(query);
    }

    /** Mönster för alla cachade resultat av en söktyp. */
    public static String resultsOfType(String type) {
        return PREFIX + "cache:" + type + ":*";
    }

    public static String queryVector(String query) {
        return PREFIX + "qvec:" + Hasher.sha256(query);
    }

    public static String stat(String name) {
        return PREFIX + "stats:" + name;
    }

    /** Räknare för antal sökningar av en viss typ. */
    public static String searchCount(String type) {
        return stat(type + "_count");
    }
}
