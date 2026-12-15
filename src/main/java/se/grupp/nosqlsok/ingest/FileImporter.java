package se.grupp.nosqlsok.ingest;

import org.bson.Document;
import redis.clients.jedis.JedisPooled;
import se.grupp.nosqlsok.cache.SearchCache;
import se.grupp.nosqlsok.embedding.OllamaEmbeddingClient;
import se.grupp.nosqlsok.repository.DocumentRepository;

import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Läser in en fil eller alla filer i en katalog och sparar dem i MongoDB.
 *
 * Varje fil hamnar i ett av följande utfall:
 *   NY          – ny fil, sparas med chunks och vektorer
 *   UPPDATERAD  – samma sökväg men nytt innehåll, chunks skapas om
 *   OFÖRÄNDRAD  – samma sökväg och samma hash, ingenting görs
 *   DUBBLETT    – samma innehåll som en annan redan importerad fil
 *   HOPPAR ÖVER – tom fil eller format som inte stöds
 *   FEL         – filen kunde inte läsas eller vektorer kunde inte skapas
 */
public class FileImporter {

    private static final Set<String> SUPPORTED_EXTENSIONS = Set.of("txt", "md");

    private final DocumentRepository repository;
    private final Chunker chunker;
    private final OllamaEmbeddingClient embeddings;
    private final JedisPooled redis;
    private final SearchCache cache;

    public FileImporter(DocumentRepository repository, Chunker chunker,
                        OllamaEmbeddingClient embeddings, JedisPooled redis, SearchCache cache) {
        this.repository = repository;
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.redis = redis;
        this.cache = cache;
    }

    /**
     * Importerar en fil eller alla filer i en katalog.
     *
     * @return sammanfattning av vad som hände med filerna (används också av testerna)
     */
    public ImportSummary importPath(String input) {
        ImportSummary summary = new ImportSummary();
        String cleaned = input.strip().replace("\"", "");
        if (cleaned.isEmpty()) {
            System.out.println("Användning: import <fil eller katalog>");
            return summary;
        }

        Path path;
        try {
            path = Path.of(cleaned);
        } catch (InvalidPathException e) {
            System.out.println("[FEL] Ogiltig sökväg: " + cleaned);
            summary.failed++;
            return summary;
        }
        if (!Files.exists(path)) {
            System.out.println("[FEL] Sökvägen finns inte: " + cleaned);
            summary.failed++;
            return summary;
        }

        if (Files.isDirectory(path)) {
            List<Path> files;
            try (Stream<Path> stream = Files.walk(path)) {
                files = stream.filter(Files::isRegularFile).sorted().toList();
            } catch (IOException e) {
                System.out.println("[FEL] Kunde inte läsa katalogen: " + e.getMessage());
                summary.failed++;
                return summary;
            }
            if (files.isEmpty()) {
                System.out.println("[INFO] Katalogen innehåller inga filer: " + cleaned);
                return summary;
            }
            for (Path file : files) {
                importFile(file, summary);
            }
        } else {
            importFile(path, summary);
        }
        summary.print();
        updateCounters(summary);
        return summary;
    }

    private void importFile(Path file, ImportSummary summary) {
        String fileName = file.getFileName().toString();

        String extension = extensionOf(fileName);
        if (!SUPPORTED_EXTENSIONS.contains(extension)) {
            String reason = extension.isEmpty() ? "saknar filändelse" : "formatet stöds inte (." + extension + ")";
            System.out.println("[HOPPAR ÖVER] " + fileName + " – " + reason);
            summary.skipped++;
            return;
        }

        String content;
        try {
            content = Files.readString(file, StandardCharsets.UTF_8);
        } catch (CharacterCodingException e) {
            System.out.println("[FEL]         " + fileName + " – filen är inte sparad som UTF-8");
            summary.failed++;
            return;
        } catch (IOException e) {
            System.out.println("[FEL]         " + fileName + " – kunde inte läsas: " + e.getMessage());
            summary.failed++;
            return;
        }
        if (content.startsWith("﻿")) {   // ta bort BOM som vissa Windows-program lägger till
            content = content.substring(1);
        }
        if (content.isBlank()) {
            System.out.println("[HOPPAR ÖVER] " + fileName + " – filen är tom");
            summary.skipped++;
            return;
        }

        String hash = Hasher.sha256(content);
        String key = file.toAbsolutePath().normalize().toString();
        Optional<Document> existing = repository.findByPath(key);

        if (existing.isPresent() && hash.equals(existing.get().getString("contentHash"))) {
            System.out.println("[OFÖRÄNDRAD]  " + fileName + " – redan importerad");
            summary.unchanged++;
            return;
        }
        if (existing.isEmpty()) {
            Optional<Document> sameContent = repository.findByHash(hash);
            if (sameContent.isPresent()) {
                System.out.println("[DUBBLETT]    " + fileName + " – samma innehåll som "
                        + displayName(sameContent.get().getString("path")));
                summary.duplicates++;
                return;
            }
        }

        // Skapa chunks och vektorer innan något sparas, så att ett fel mot Ollama
        // inte lämnar ett halvfärdigt dokument i databasen
        List<String> chunkTexts = chunker.split(content);
        List<float[]> vectors = new ArrayList<>();
        try {
            for (String chunk : chunkTexts) {
                vectors.add(embeddings.embed(chunk));
            }
        } catch (IOException e) {
            System.out.println("[FEL]         " + fileName + " – kunde inte skapa vektorer: " + e.getMessage());
            summary.failed++;
            return;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.out.println("[FEL]         " + fileName + " – avbruten");
            summary.failed++;
            return;
        }

        repository.save(existing.orElse(null), key, fileName, content, hash, chunkTexts, vectors);
        summary.chunks += chunkTexts.size();

        if (existing.isPresent()) {
            System.out.println("[UPPDATERAD]  " + fileName + " – nytt innehåll, " + chunkTexts.size() + " chunks skapade om");
            summary.updated++;
        } else {
            System.out.println("[NY]          " + fileName + " – " + chunkTexts.size() + " chunks");
            summary.added++;
        }
    }

    /**
     * Räknare i Redis, och tömning av cachade sökresultat när databasen har ändrats.
     * Ett fel här ska inte stoppa importen.
     */
    private void updateCounters(ImportSummary summary) {
        try {
            redis.incrBy("stats:documents_imported", summary.added + summary.updated);
            redis.incrBy("stats:chunks_imported", summary.chunks);
            if (summary.added + summary.updated > 0) {
                int removed = cache.clearResults();
                if (removed > 0) {
                    System.out.println("[INFO] Tömde " + removed + " cachade sökresultat eftersom databasen har ändrats");
                }
            }
        } catch (Exception e) {
            System.out.println("[VARNING] Kunde inte uppdatera Redis: " + e.getMessage());
        }
    }

    private static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(dot + 1).toLowerCase() : "";
    }

    /** Visar "mapp/fil.txt" i stället för hela den absoluta sökvägen. */
    private static String displayName(String path) {
        Path p = Path.of(path);
        Path parent = p.getParent();
        return parent == null || parent.getFileName() == null
                ? p.getFileName().toString()
                : parent.getFileName() + "/" + p.getFileName();
    }
}
