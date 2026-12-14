# nosql-sok

Kommandoradsprogram i Java som importerar .txt- och .md-filer till MongoDB, söker med fulltext och vektorer (lokal embedding-modell via Ollama) och använder Redis för cache, räknare och sökhistorik.

## Krav

- Java 21 eller senare
- Maven
- Docker Desktop (eller Docker Engine med Compose)

## Kom igång

1. Skapa inställningsfilen och sätt ett eget lösenord:

   ```bash
   cp .env.example .env
   ```

2. Starta MongoDB, Redis och Ollama:

   ```bash
   docker compose up -d
   ```

   MongoDB Atlas Local tar ungefär en halv minut att bli klar första gången. Kontrollera med `docker compose ps` att alla tjänster är `healthy` eller `running`.

3. Ladda ner embedding-modellen (görs en gång, cirka 270 MB):

   ```bash
   docker compose exec ollama ollama pull nomic-embed-text
   ```

   Kör du redan Ollama direkt på datorn räcker `ollama pull nomic-embed-text`. Ta då bort tjänsten `ollama` ur `docker-compose.yml`, annars krockar port 11434.

4. Bygg och kontrollera att allt svarar:

   ```bash
   mvn -q compile exec:java -Dexec.args="check"
   ```

   Förväntad utskrift:

   ```
   [OK]  MongoDB 8.x.x (databas 'nosqlsok')
   [OK]  Redis svarar PONG
   [OK]  Ollama nomic-embed-text ger vektorer med 768 dimensioner
   ```

5. Starta det interaktiva läget:

   ```bash
   mvn -q compile exec:java
   ```

## Kommandon

| Kommando | Vad det gör |
|---|---|
| `import <sökväg>` | Importerar en fil eller alla .txt/.md-filer i en katalog. Dubbletter och oförändrade filer hoppas över med hjälp av SHA-256. |
| `search <ord>` | Fulltextsökning med svensk ordstamning. Visar fil, chunk, poäng och utdrag. |
| `vsearch <fråga>` | Vektorsökning. Hittar text med liknande innebörd även om orden skiljer sig. |
| `history` | De senaste sökningarna (Redis-lista med LPUSH och LTRIM) |
| `stats` | Antal dokument och chunks samt räknare och cachestatistik från Redis |
| `check` | Kontrollerar anslutningen till MongoDB, Redis och Ollama |

## Ansvarsfördelning mellan databaserna

| Tjänst | Används till |
|---|---|
| MongoDB | Beständig lagring av dokument, chunks och vektorer. Fulltextindex och vektorindex. |
| Redis | Cache med TTL, räknare med INCR, sökhistorik med LPUSH och LTRIM |
| Ollama | Lokal embedding-modell som gör om text till vektorer |

## Projektstruktur

```
src/main/java/se/grupp/nosqlsok/
  App.java                       Startpunkt
  cli/CommandLoop.java           Kommandotolken
  config/AppConfig.java          Läser .env
  db/MongoConnection.java        Anslutning till MongoDB
  db/RedisConnection.java        Anslutning till Redis
  embedding/OllamaEmbeddingClient.java   Hämtar vektorer från Ollama
testdata/                        Testmaterial att importera
```

## Arbetssätt i Git

- `main` ska alltid gå att bygga och köra.
- Varje ny funktion görs i en egen branch, till exempel `feature/import` eller `feature/redis-cache`.
- Slå ihop via pull request som någon annan i gruppen har granskat.
