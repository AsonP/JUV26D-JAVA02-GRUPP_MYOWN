package se.grupp.nosqlsok.cli;

import redis.clients.jedis.JedisPooled;
import se.grupp.nosqlsok.cache.SearchHistory;
import se.grupp.nosqlsok.config.AppConfig;
import se.grupp.nosqlsok.db.MongoConnection;
import se.grupp.nosqlsok.db.RedisConnection;
import se.grupp.nosqlsok.embedding.OllamaEmbeddingClient;
import se.grupp.nosqlsok.ingest.FileImporter;
import se.grupp.nosqlsok.repository.DocumentRepository;
import se.grupp.nosqlsok.search.SearchHit;
import se.grupp.nosqlsok.search.SearchService;

import java.util.List;
import java.util.Scanner;

/**
 * Kommandotolken. Läser ett kommando i taget och skriver ut resultatet.
 */
public class CommandLoop {

    private final AppConfig config;
    private final MongoConnection mongo;
    private final RedisConnection redis;
    private final OllamaEmbeddingClient embeddings;
    private final FileImporter importer;
    private final SearchService search;
    private final SearchHistory history;
    private final DocumentRepository repository;
    private final Scanner in = new Scanner(System.in);

    public CommandLoop(AppConfig config, MongoConnection mongo, RedisConnection redis,
                       OllamaEmbeddingClient embeddings, FileImporter importer, SearchService search,
                       SearchHistory history, DocumentRepository repository) {
        this.config = config;
        this.mongo = mongo;
        this.redis = redis;
        this.embeddings = embeddings;
        this.importer = importer;
        this.search = search;
        this.history = history;
        this.repository = repository;
    }

    public void run() {
        System.out.println("nosql-sok – skriv 'help' för kommandon");
        while (true) {
            System.out.print("> ");
            if (!in.hasNextLine()) {
                return;
            }
            if (!execute(in.nextLine())) {
                return;
            }
        }
    }

    /** Kör ett enskilt kommando, t.ex. "check" eller "import dokument/stader", och avsluta. */
    public void runOnce(String line) {
        execute(line);
    }

    /** Returnerar false när programmet ska avslutas. */
    private boolean execute(String line) {
        String trimmed = line.trim();
        if (trimmed.isEmpty()) {
            return true;
        }
        String[] parts = trimmed.split("\\s+", 2);
        String command = parts[0].toLowerCase();
        String argument = parts.length > 1 ? parts[1] : "";

        try {
            switch (command) {
                case "help" -> printHelp();
                case "check" -> check();
                case "import" -> importer.importPath(argument);
                case "search" -> fullTextSearch(argument);
                case "vsearch" -> vectorSearch(argument);
                case "hsearch" -> hybridSearch(argument);
                case "history" -> printHistory();
                case "stats" -> printStats();
                case "reset" -> reset();
                case "exit", "quit" -> {
                    System.out.println("Hej då!");
                    return false;
                }
                default -> System.out.println("Okänt kommando: " + command + " (skriv 'help')");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        } catch (Exception e) {
            // Ett fel i ett kommando ska inte krascha hela programmet
            System.out.println("[FEL] " + e.getMessage());
        }
        return true;
    }

    private void printHelp() {
        System.out.println("""
                Kommandon:
                  import <sökväg>   Importera en fil eller alla .txt/.md-filer i en katalog
                  search <ord>      Fulltextsökning (exakta ord, svensk ordstamning)
                  vsearch <fråga>   Vektorsökning (liknande innebörd)
                  hsearch <fråga>   Hybridsökning (fulltext och vektor tillsammans)
                  history           Visa de senaste sökningarna
                  stats             Visa räknare och cachestatistik
                  reset             Ta bort alla dokument och chunks (t.ex. för att prova ny chunkstorlek)
                  check             Kontrollera anslutning till MongoDB, Redis och Ollama
                  help              Visa den här hjälpen
                  exit              Avsluta""");
    }

    private void fullTextSearch(String query) {
        if (query.isBlank()) {
            System.out.println("Användning: search <ord>");
            return;
        }
        printOutcome(search.fullText(query), "textScore", "");
    }

    private void vectorSearch(String query) throws Exception {
        if (query.isBlank()) {
            System.out.println("Användning: vsearch <fråga>");
            return;
        }
        String noHits = search.vectorMinScore() > 0
                ? " (ingen träff hade likhet över " + search.vectorMinScore() + ")"
                : "";
        printOutcome(search.vector(query), "likhet", noHits);
    }

    private void hybridSearch(String query) throws Exception {
        if (query.isBlank()) {
            System.out.println("Användning: hsearch <fråga>");
            return;
        }
        printOutcome(search.hybrid(query), "hybridpoäng", "");
    }

    private void printOutcome(SearchService.Outcome outcome, String scoreLabel, String noHitsDetail) {
        if (outcome.fromCache()) {
            System.out.printf("[CACHE HIT]  %d ms – från Redis, giltig %d s till%n",
                    outcome.millis(), outcome.secondsLeft());
        } else {
            System.out.printf("[CACHE MISS] %d ms – från MongoDB%s%n", outcome.millis(),
                    outcome.vectorFromCache() ? ", frågevektor från Redis" : "");
        }

        List<SearchHit> hits = outcome.hits();
        if (hits.isEmpty()) {
            System.out.println("Inga träffar" + noHitsDetail + ".");
            return;
        }
        for (int i = 0; i < hits.size(); i++) {
            SearchHit hit = hits.get(i);
            System.out.printf("%d. %s (chunk %d)  %s %.3f%n", i + 1, hit.fileName(), hit.chunkIndex(),
                    scoreLabel, hit.score());
            System.out.println("   " + hit.snippet());
        }
    }

    private void reset() {
        System.out.print("Detta tar bort alla dokument och chunks i MongoDB. Skriv 'ja' för att fortsätta: ");
        if (!in.hasNextLine() || !in.nextLine().trim().equalsIgnoreCase("ja")) {
            System.out.println("Avbrutet.");
            return;
        }
        repository.deleteAll();
        int removed = search.reset();
        System.out.println("[OK] Dokument och chunks borttagna, " + removed + " cachade sökresultat tömda. "
                + "Importera igen med 'import <sökväg>'.");
    }

    private void printHistory() {
        List<String> entries = history.latest(10);
        if (entries.isEmpty()) {
            System.out.println("Inga sökningar än.");
            return;
        }
        entries.forEach(entry -> System.out.println("  " + entry));
    }

    private void printStats() {
        JedisPooled r = redis.client();
        long hits = counter(r, "stats:cache_hits");
        long misses = counter(r, "stats:cache_misses");
        long total = hits + misses;

        System.out.println("MongoDB:");
        System.out.println("  dokument:            " + repository.countDocuments());
        System.out.println("  chunks:              " + repository.countChunks());
        System.out.println("Redis-räknare:");
        System.out.println("  importerade dokument: " + counter(r, "stats:documents_imported"));
        System.out.println("  importerade chunks:   " + counter(r, "stats:chunks_imported"));
        System.out.println("  fulltextsökningar:    " + counter(r, "stats:search_count"));
        System.out.println("  vektorsökningar:      " + counter(r, "stats:vsearch_count"));
        System.out.println("  hybridsökningar:      " + counter(r, "stats:hsearch_count"));
        System.out.printf("  cache: %d träffar, %d missar%s%n", hits, misses,
                total > 0 ? " (%d %% träffar)".formatted(Math.round(100.0 * hits / total)) : "");
    }

    private static long counter(JedisPooled redis, String key) {
        String value = redis.get(key);
        return value == null ? 0 : Long.parseLong(value);
    }

    private void check() {
        try {
            System.out.println("[OK]  MongoDB " + mongo.ping() + " (databas '" + config.mongoDatabase() + "')");
        } catch (Exception e) {
            System.out.println("[FEL] MongoDB: " + e.getMessage());
        }
        try {
            System.out.println("[OK]  Redis svarar " + redis.ping());
        } catch (Exception e) {
            System.out.println("[FEL] Redis: " + e.getMessage());
        }
        try {
            float[] vector = embeddings.embed("test");
            System.out.println("[OK]  Ollama " + embeddings.model() + " ger vektorer med "
                    + vector.length + " dimensioner");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            System.out.println("[FEL] Ollama: " + e.getMessage()
                    + " (har modellen laddats ner med 'ollama pull " + embeddings.model() + "'?)");
        }
    }
}
