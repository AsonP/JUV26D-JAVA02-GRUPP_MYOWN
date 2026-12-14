package se.grupp.nosqlsok.config;

import io.github.cdimascio.dotenv.Dotenv;

/**
 * Läser inställningar från .env (eller miljövariabler). Inga lösenord i koden.
 */
public record AppConfig(
        String mongoUser,
        String mongoPassword,
        String mongoHost,
        int mongoPort,
        String mongoDatabase,
        String redisHost,
        int redisPort,
        String ollamaUrl,
        String embeddingModel,
        int cacheTtlSeconds,
        int chunkMaxWords,
        int chunkOverlapWords,
        double vectorMinScore) {

    public static AppConfig load() {
        Dotenv env = Dotenv.configure().ignoreIfMissing().load();
        return new AppConfig(
                required(env, "MONGO_USER"),
                required(env, "MONGO_PASSWORD"),
                env.get("MONGO_HOST", "localhost"),
                Integer.parseInt(env.get("MONGO_PORT", "27017")),
                env.get("MONGO_DATABASE", "nosqlsok"),
                env.get("REDIS_HOST", "localhost"),
                Integer.parseInt(env.get("REDIS_PORT", "6379")),
                env.get("OLLAMA_URL", "http://localhost:11434"),
                env.get("EMBEDDING_MODEL", "nomic-embed-text"),
                Integer.parseInt(env.get("CACHE_TTL_SECONDS", "300")),
                Integer.parseInt(env.get("CHUNK_MAX_WORDS", "220")),
                Integer.parseInt(env.get("CHUNK_OVERLAP_WORDS", "30")),
                Double.parseDouble(env.get("VECTOR_MIN_SCORE", "0")));
    }

    /** Anslutningssträng för Atlas Local, directConnection krävs för enskild nod. */
    public String mongoConnectionString() {
        return "mongodb://%s:%s@%s:%d/?directConnection=true&authSource=admin&serverSelectionTimeoutMS=5000"
                .formatted(mongoUser, mongoPassword, mongoHost, mongoPort);
    }

    private static String required(Dotenv env, String key) {
        String value = env.get(key);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Saknar " + key + " i .env eller miljövariabler");
        }
        return value;
    }
}
