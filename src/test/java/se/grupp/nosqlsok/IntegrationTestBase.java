package se.grupp.nosqlsok;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import se.grupp.nosqlsok.config.AppConfig;
import se.grupp.nosqlsok.db.MongoConnection;
import se.grupp.nosqlsok.db.RedisConnection;
import se.grupp.nosqlsok.embedding.OllamaEmbeddingClient;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Gemensam grund för integrationstester mot riktiga MongoDB, Redis och Ollama i Docker.
 *
 * Testerna rör aldrig programmets riktiga data:
 *   MongoDB – egen databas, nosqlsok_test
 *   Redis   – databas 1 (programmet använder databas 0)
 *
 * Om tjänsterna inte är igång hoppas testerna över i stället för att misslyckas.
 * Starta dem med 'docker compose up -d'.
 */
@Tag("integration")
public abstract class IntegrationTestBase {

    protected static final String TEST_DATABASE = "nosqlsok_test";
    protected static final int TEST_REDIS_DATABASE = 1;

    protected static AppConfig config;
    protected static MongoConnection mongo;
    protected static RedisConnection redis;
    protected static OllamaEmbeddingClient embeddings;

    @BeforeAll
    static void connect() {
        try {
            config = AppConfig.load().withDatabase(TEST_DATABASE);
        } catch (IllegalStateException e) {
            assumeTrue(false, "Hittar ingen .env – " + e.getMessage());
        }
        mongo = new MongoConnection(config);
        redis = new RedisConnection(config, TEST_REDIS_DATABASE);
        embeddings = new OllamaEmbeddingClient(config);

        assumeTrue(responds(() -> mongo.ping()), "MongoDB svarar inte – kör 'docker compose up -d'");
        assumeTrue(responds(() -> redis.ping()), "Redis svarar inte – kör 'docker compose up -d'");
        assumeTrue(responds(() -> embeddings.embed("test")),
                "Ollama svarar inte eller saknar modellen " + config.embeddingModel());
    }

    @AfterAll
    static void disconnect() {
        if (mongo != null) {
            mongo.close();
        }
        if (redis != null) {
            redis.close();
        }
        if (embeddings != null) {
            embeddings.close();
        }
    }

    private interface Check {
        void run() throws Exception;
    }

    private static boolean responds(Check check) {
        try {
            check.run();
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
