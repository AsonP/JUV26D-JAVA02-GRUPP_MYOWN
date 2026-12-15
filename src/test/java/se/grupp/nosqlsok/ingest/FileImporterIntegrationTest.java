package se.grupp.nosqlsok.ingest;

import org.bson.Document;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import se.grupp.nosqlsok.IntegrationTestBase;
import se.grupp.nosqlsok.cache.SearchCache;
import se.grupp.nosqlsok.repository.DocumentRepository;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Testar importen mot riktiga MongoDB, Redis och Ollama, med alla kantfall
 * som uppgiften räknar upp: ny fil, oförändrad fil, uppdaterad fil, dubblett,
 * tom fil, format som inte stöds och sökväg som inte finns.
 */
class FileImporterIntegrationTest extends IntegrationTestBase {

    private static final String VENEDIG = "Venedig är byggt på små öar i en lagun. "
            + "Staden har många kanaler och broar, och man åker gondol i stället för bil.";
    private static final String KIRUNA = "Kiruna ligger norr om polcirkeln. "
            + "På vintern kan man se norrsken och på sommaren går solen aldrig ner.";

    @TempDir
    Path dir;

    private DocumentRepository repository;
    private SearchCache cache;
    private FileImporter importer;

    @BeforeEach
    void setUp() {
        repository = new DocumentRepository(mongo.database());
        repository.deleteAll();
        redis.client().flushDB();
        cache = new SearchCache(redis.client(), 60);
        importer = new FileImporter(repository, new Chunker(150, 20), embeddings, redis.client(), cache);
    }

    private Path write(String name, String content) throws IOException {
        Path file = dir.resolve(name);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content);
    }

    @Test
    @DisplayName("Ny fil sparas som dokument med chunks")
    void newFileIsImported() throws IOException {
        Path file = write("venedig.txt", VENEDIG);

        ImportSummary summary = importer.importPath(file.toString());

        assertEquals(1, summary.added());
        assertEquals(1, repository.countDocuments());
        assertEquals(1, repository.countChunks());
    }

    @Test
    @DisplayName("Samma fil två gånger blir oförändrad andra gången")
    void sameFileTwiceIsUnchanged() throws IOException {
        Path file = write("venedig.txt", VENEDIG);
        importer.importPath(file.toString());

        ImportSummary second = importer.importPath(file.toString());

        assertEquals(0, second.added());
        assertEquals(1, second.unchanged());
        assertEquals(1, repository.countDocuments());
    }

    @Test
    @DisplayName("Ändrad fil uppdateras och får nya chunks")
    void changedFileIsUpdated() throws IOException {
        Path file = write("venedig.txt", VENEDIG);
        importer.importPath(file.toString());
        Files.writeString(file, VENEDIG + " Glas tillverkas på ön Murano.");

        ImportSummary second = importer.importPath(file.toString());

        assertEquals(1, second.updated());
        assertEquals(1, repository.countDocuments(), "Ingen ny post ska skapas för samma fil");
        Document chunk = mongo.database().getCollection("chunks").find().first();
        assertNotNull(chunk);
        assertTrue(chunk.getString("text").contains("Murano"), "Chunken ska ha det nya innehållet");
    }

    @Test
    @DisplayName("Fil med samma innehåll som en annan räknas som dubblett")
    void duplicateContentIsDetected() throws IOException {
        write("a/venedig.txt", VENEDIG);
        write("b/venedig-kopia.txt", VENEDIG);

        ImportSummary summary = importer.importPath(dir.toString());

        assertEquals(1, summary.added());
        assertEquals(1, summary.duplicates());
        assertEquals(1, repository.countDocuments());
    }

    @Test
    @DisplayName("Tom fil hoppas över")
    void emptyFileIsSkipped() throws IOException {
        Path file = write("tom.txt", "   \n\n ");

        ImportSummary summary = importer.importPath(file.toString());

        assertEquals(1, summary.skipped());
        assertEquals(0, repository.countDocuments());
    }

    @Test
    @DisplayName("Format som inte stöds hoppas över")
    void unsupportedFormatIsSkipped() throws IOException {
        write("bild.png", "inte en text");
        write("rapport.pdf", "inte heller en text");

        ImportSummary summary = importer.importPath(dir.toString());

        assertEquals(2, summary.skipped());
        assertEquals(0, repository.countDocuments());
    }

    @Test
    @DisplayName("Sökväg som inte finns ger fel utan att något sparas")
    void missingPathFails() {
        ImportSummary summary = importer.importPath(dir.resolve("finns-inte").toString());

        assertEquals(1, summary.failed());
        assertEquals(0, repository.countDocuments());
    }

    @Test
    @DisplayName("Katalog med blandade filer ger rätt utfall för varje fil")
    void mixedDirectory() throws IOException {
        write("venedig.txt", VENEDIG);
        write("kiruna.md", "# Kiruna\n\n" + KIRUNA);
        write("kopia.txt", VENEDIG);
        write("tom.txt", "");
        write("bild.png", "x");

        ImportSummary summary = importer.importPath(dir.toString());

        assertEquals(2, summary.added());
        assertEquals(1, summary.duplicates());
        assertEquals(2, summary.skipped());
        assertEquals(0, summary.failed());
        assertEquals(2, repository.countDocuments());
    }

    @Test
    @DisplayName("Varje chunk får en vektor med lika många dimensioner som modellen ger")
    void chunksHaveEmbeddings() throws Exception {
        importer.importPath(write("kiruna.txt", KIRUNA).toString());

        Document chunk = mongo.database().getCollection("chunks").find().first();
        assertNotNull(chunk);
        List<Double> vector = chunk.getList("embedding", Double.class);
        assertEquals(embeddings.embed("test").length, vector.size());
        assertEquals("kiruna.txt", chunk.getString("fileName"));
    }

    @Test
    @DisplayName("Import räknar upp räknarna i Redis med INCR")
    void importUpdatesCounters() throws IOException {
        write("venedig.txt", VENEDIG);
        write("kiruna.txt", KIRUNA);

        importer.importPath(dir.toString());

        assertEquals("2", redis.client().get("stats:documents_imported"));
        assertEquals("2", redis.client().get("stats:chunks_imported"));
    }

    @Test
    @DisplayName("Import som ändrar databasen tömmer cachade sökresultat")
    void importClearsCachedResults() throws IOException {
        cache.putResults("search", "kanaler", List.of());
        assertTrue(cache.getResults("search", "kanaler").isPresent());

        importer.importPath(write("venedig.txt", VENEDIG).toString());

        assertTrue(cache.getResults("search", "kanaler").isEmpty(), "Gamla sökresultat ska ha tömts");
    }
}
