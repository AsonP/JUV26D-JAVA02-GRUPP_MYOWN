package se.grupp.nosqlsok;

import se.grupp.nosqlsok.cache.SearchCache;
import se.grupp.nosqlsok.cache.SearchHistory;
import se.grupp.nosqlsok.cli.CommandLoop;
import se.grupp.nosqlsok.config.AppConfig;
import se.grupp.nosqlsok.db.MongoConnection;
import se.grupp.nosqlsok.db.RedisConnection;
import se.grupp.nosqlsok.embedding.OllamaEmbeddingClient;
import se.grupp.nosqlsok.ingest.Chunker;
import se.grupp.nosqlsok.ingest.FileImporter;
import se.grupp.nosqlsok.repository.DocumentRepository;
import se.grupp.nosqlsok.search.FullTextSearch;
import se.grupp.nosqlsok.search.SearchService;
import se.grupp.nosqlsok.search.VectorSearch;

public class App {

    public static void main(String[] args) {
        AppConfig config;
        try {
            config = AppConfig.load();
        } catch (IllegalStateException e) {
            System.err.println(e.getMessage() + " – kopiera .env.example till .env");
            System.exit(1);
            return;
        }

        try (MongoConnection mongo = new MongoConnection(config);
             RedisConnection redis = new RedisConnection(config)) {

            OllamaEmbeddingClient embeddings = new OllamaEmbeddingClient(config);
            DocumentRepository repository = new DocumentRepository(mongo.database());
            SearchCache cache = new SearchCache(redis.client(), config.cacheTtlSeconds());
            SearchHistory history = new SearchHistory(redis.client());

            Chunker chunker = new Chunker(config.chunkMaxWords(), config.chunkOverlapWords());
            FileImporter importer = new FileImporter(repository, chunker, embeddings, redis.client(), cache);

            SearchService search = new SearchService(
                    new FullTextSearch(mongo.database()),
                    new VectorSearch(mongo.database()),
                    embeddings, cache, history, redis.client(), config.vectorMinScore());

            CommandLoop cli = new CommandLoop(config, mongo, redis, embeddings, importer, search,
                    history, repository);
            if (args.length > 0) {
                cli.runOnce(String.join(" ", args));
            } else {
                cli.run();
            }
        } catch (com.mongodb.MongoException e) {
            System.err.println("[FEL] MongoDB: " + e.getMessage()
                    + " – kör 'docker compose ps' och kontrollera att MongoDB är healthy");
            System.exit(1);
        }
    }
}
