package se.grupp.nosqlsok.db;

import com.mongodb.client.MongoClient;
import com.mongodb.client.MongoClients;
import com.mongodb.client.MongoDatabase;
import org.bson.Document;
import se.grupp.nosqlsok.config.AppConfig;

/**
 * MongoDB är den beständiga källan till sanning: dokument, chunks och vektorer.
 */
public class MongoConnection implements AutoCloseable {

    private final MongoClient client;
    private final MongoDatabase database;

    public MongoConnection(AppConfig config) {
        this.client = MongoClients.create(config.mongoConnectionString());
        this.database = client.getDatabase(config.mongoDatabase());
    }

    public MongoDatabase database() {
        return database;
    }

    /** Skickar ping och returnerar serverns versionsnummer. */
    public String ping() {
        database.runCommand(new Document("ping", 1));
        Document info = client.getDatabase("admin").runCommand(new Document("buildInfo", 1));
        return info.getString("version");
    }

    @Override
    public void close() {
        client.close();
    }
}
