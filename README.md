# nosql-sok – användarmanual

Ett kommandoradsprogram i Java som läser in textdokument (.txt och .md) i MongoDB och låter dig söka i dem på tre sätt:

- **Fulltextsökning** hittar texter där orden står, även i böjd form ("kanalerna" hittar "kanaler").
- **Vektorsökning** hittar texter med liknande innebörd, även när orden skiljer sig ("stad byggd på vatten" hittar Venedig).
- **Hybridsökning** kombinerar de båda.

Redis används som cache, så att en fråga som redan ställts besvaras direkt, och för räknare och sökhistorik. Vektorerna skapas av en lokal AI-modell (`bge-m3`) som körs i Ollama. Ingenting skickas till internet och ingen API-nyckel behövs.

Kunskapsbasen består av texter om 15 städer i `dokument/stader/`.

---

## Innehåll

1. [Krav](#1-krav)
2. [Installation första gången](#2-installation-första-gången)
3. [Starta programmet](#3-starta-programmet)
4. [Kommandon](#4-kommandon)
5. [Förslag på arbetsgång och demo](#5-förslag-på-arbetsgång-och-demo)
6. [Dokumenten och kantfallen](#6-dokumenten-och-kantfallen)
7. [Inställningar i .env](#7-inställningar-i-env)
8. [Så fungerar programmet](#8-så-fungerar-programmet)
9. [Tester](#9-tester)
10. [Felsökning](#10-felsökning)
11. [Arbeta i Git](#11-arbeta-i-git)

---

## 1. Krav

- **Java 21** eller senare
- **IntelliJ IDEA**, som har Maven inbyggt. Maven behöver inte installeras separat.
- **Docker Desktop**, som kör MongoDB, Redis och Ollama
- Cirka **4 GB ledigt diskutrymme**, främst för AI-modellen

---

## 2. Installation första gången

Gör stegen **i den här ordningen**. Steg 2 måste vara klart innan steg 3, annars skapas MongoDB utan användare och inloggningen misslyckas (se [Felsökning](#10-felsökning)).

**Steg 1. Klona projektet**
```powershell
git clone https://github.com/AsonP/JUV26D-JAVA02-GRUPP_MYOWN.git
cd JUV26D-JAVA02-GRUPP_MYOWN
```

**Steg 2. Skapa din egen inställningsfil**
```powershell
copy .env.example .env
```
Öppna `.env` och byt `MONGO_PASSWORD=byt-mig` mot ett eget lösenord. Filen `.env` checkas aldrig in i Git.

**Steg 3. Starta MongoDB, Redis och Ollama**
```powershell
docker compose up -d
```
Vänta tills MongoDB är klar. Kontrollera med:
```powershell
docker compose ps
```
MongoDB ska visa `(healthy)`. Det tar ungefär en halv minut första gången.

**Steg 4. Ladda ner AI-modellen** (görs en gång, cirka 1,2 GB)
```powershell
docker compose exec ollama ollama pull bge-m3
```

**Steg 5. Öppna projektet i IntelliJ**
Välj **File → Open** och välj projektmappen. Vänta tills IntelliJ har laddat ner alla bibliotek (förloppet syns längst ner till höger).

**Steg 6. Kontrollera att allt fungerar**
Starta programmet (se nästa avsnitt) och skriv `check`. Du ska få tre gröna rader:
```
[OK]  MongoDB 8.x.x (databas 'nosqlsok')
[OK]  Redis svarar PONG
[OK]  Ollama bge-m3 ger vektorer med 1024 dimensioner
```

**Steg 7. Läs in dokumenten**
```
import dokument/stader
import dokument/kantfall
```

Nu är programmet klart att använda.

---

## 3. Starta programmet

Öppna `src/main/java/se/grupp/nosqlsok/App.java` i IntelliJ och klicka på den gröna pilen vid `main`. Programmet startar i körfönstret längst ner:

```
nosql-sok – skriv 'help' för kommandon
>
```

Skriv ett kommando efter `>` och tryck Enter. Tecknet `>` skriver du inte själv.

Avsluta med `exit`, eller med den röda fyrkanten i IntelliJ.

**Kom ihåg:** Docker måste vara igång innan programmet startas. Om du ändrar något i `.env` måste programmet startas om.

---

## 4. Kommandon

### Översikt

| Kommando | Vad det gör |
|---|---|
| `import <sökväg>` | Läser in en fil eller alla .txt- och .md-filer i en mapp |
| `search <ord>` | Fulltextsökning: hittar texter där orden står |
| `vsearch <fråga>` | Vektorsökning: hittar texter med liknande innebörd |
| `hsearch <fråga>` | Hybridsökning: kombinerar fulltext och vektor |
| `history` | Visar de senaste sökningarna |
| `stats` | Visar antal dokument, räknare och hur ofta cachen träffar |
| `reset` | Tar bort alla dokument ur databasen |
| `check` | Kontrollerar att MongoDB, Redis och Ollama svarar |
| `help` | Visar listan över kommandon |
| `exit` | Avslutar programmet |

Stora och små bokstäver spelar ingen roll i frågorna, och ett frågetecken på slutet tas bort. `Var kan man se norrsken?` och `var kan man se norrsken` räknas alltså som samma fråga.

---

### `import <sökväg>`

Läser in en enskild fil eller alla filer i en mapp, inklusive undermappar. Sökvägen anges relativt projektmappen.

```
> import dokument/stader
[NY]          amsterdam.txt – 1 chunks
[NY]          carcassonne.txt – 1 chunks
...
[NY]          stockholm.md – 3 chunks
Klart: 15 nya, 0 uppdaterade, 0 oförändrade, 0 dubbletter, 0 överhoppade, 0 fel. 24 chunks sparade.
```

För varje fil räknas en SHA-256-hash av innehållet, ett slags fingeravtryck. Med hjälp av den får varje fil ett av följande utfall:

| Utfall | Betyder |
|---|---|
| `[NY]` | Filen har inte importerats förut. Den sparas, delas upp i chunks och får vektorer. |
| `[OFÖRÄNDRAD]` | Filen är redan importerad och innehållet är detsamma. Inget görs. |
| `[UPPDATERAD]` | Filen är redan importerad men innehållet har ändrats. Chunks och vektorer skapas om. |
| `[DUBBLETT]` | En annan fil med exakt samma innehåll är redan importerad. Filen hoppas över. |
| `[HOPPAR ÖVER]` | Filen är tom, eller har ett format som inte stöds (allt utom .txt och .md). |
| `[FEL]` | Sökvägen finns inte, eller filen kunde inte läsas. |

Det tar en stund första gången, eftersom varje chunk skickas till AI-modellen. Kör du samma import igen blir alla filer `[OFÖRÄNDRAD]` på någon sekund.

Efter en import som ändrar databasen töms cachade sökresultat automatiskt, så att sökningar aldrig visar gammal information.

---

### `search <ord>`

Fulltextsökning med svensk ordstamning. Hittar texter där orden står, även i böjd form. Visar upp till 5 träffar med filnamn, chunk, poäng och ett utdrag runt sökordet.

```
> search kanalerna
[CACHE MISS] 63 ms – från MongoDB
1. venedig.md (chunk 0)  textScore 0.889
   …knappt fyra kilometer lång. Den mest kända bron över kanalen är Rialtobron…
2. amsterdam.txt (chunk 0)  textScore 0.764
   …Staden är känd för sina kanaler, grachten. Den halvcirkelformade kanalringen…
3. carcassonne.txt (chunk 0)  textScore 0.505
   …genom staden går även Canal du Midi, en kanal från 1600-talet…
```

**Bäst när** ett ovanligt ord står exakt i texten, till exempel `norrsken`, `Rialtobron` eller `Michelangelo`.

**Poängen (textScore)** blir högre ju fler gånger sökorden förekommer. Den kan inte jämföras mellan olika frågor.

---

### `vsearch <fråga>`

Vektorsökning. Frågan görs om till en vektor av AI-modellen och jämförs med alla chunks. Hittar texter med liknande *innebörd*, även när orden skiljer sig. Visar upp till 3 träffar.

```
> vsearch stad byggd på vatten med många broar
[CACHE MISS] 111 ms – från MongoDB
1. venedig.md (chunk 0)  likhet 0.807
2. stockholm.md (chunk 0)  likhet 0.806
3. amsterdam.txt (chunk 0)  likhet 0.788
```

Ingen av texterna innehåller meningen "stad byggd på vatten med många broar". Modellen hittar dem för att innebörden liknar frågan.

**Bäst när** frågan beskriver något med egna ord.

**Likhet** är ett tal mellan 0 och 1, där högre betyder mer lik innebörd. Träffar under `VECTOR_MIN_SCORE` i `.env` visas inte. Observera att poängen främst visar *ordningen*: rätt text hamnar normalt först, men även en svag träff kan få ganska hög poäng.

Första `vsearch` efter `reset` eller i en ny databas skapar ett vektorindex och kan ta upp till en minut.

---

### `hsearch <fråga>`

Hybridsökning. Kör både fulltext och vektorsökning och slår ihop resultaten efter *placering* med metoden Reciprocal Rank Fusion. En text som hamnar högt i båda listorna vinner. Varje träff visar var den kom ifrån.

```
> hsearch var kan man se norrsken
[CACHE MISS] 188 ms – från MongoDB, frågevektor från Redis
1. tromso.txt (chunk 0)  hybridpoäng 1.000
   [fulltext 1, vektor 1] …en av de mest populära platserna i världen för att se norrsken…
2. kiruna.md (chunk 1)  hybridpoäng 0.984
   [fulltext 2, vektor 2] …en av de bästa platserna i världen för att se norrsken…
```

`[fulltext 1, vektor 1]` betyder att texten kom på första plats i båda sökningarna. Hybridpoängen 1,0 är det högsta möjliga.

**Bäst när** frågan både innehåller ett tydligt nyckelord och beskriver något.

**Sämre när** frågan består av vanliga ord. I `hsearch varm stad nära öken` drar ordet "varm" upp Reykjavik (varma källor), och Marrakech, som vektorsökningen satte först, faller bort.

---

### Vilken sökning ska jag välja?

| Fråga | `search` | `vsearch` | `hsearch` |
|---|---|---|---|
| `norrsken` | ✔ Tromsø, Kiruna, Reykjavik | – | – |
| `var kan man se norrsken` | – | ✔ Tromsø, Kiruna | ✔ Tromsø, Kiruna |
| `stad byggd på vatten med många broar` | inga bra träffar | ✔ Venedig, Stockholm, Amsterdam | – |
| `varm stad nära öken` | – | ✔ Marrakech först | ✘ Reykjavik först |

Ingen sökmetod är bäst för alla frågor. Det är därför programmet har alla tre.

---

### Cachen: `[CACHE HIT]` och `[CACHE MISS]`

Första raden i varje sökresultat visar om svaret kom från Redis eller MongoDB:

```
[CACHE MISS] 11674 ms – från MongoDB
[CACHE HIT]  3 ms – från Redis, giltig 228 s till
```

- **CACHE MISS** betyder att frågan inte fanns i cachen. Programmet sökte i MongoDB (och anropade AI-modellen) och sparade sedan svaret i Redis.
- **CACHE HIT** betyder att samma fråga ställdes nyligen och att svaret hämtades direkt från Redis. "Giltig 228 s till" visar hur länge svaret finns kvar innan det tas bort (TTL, livslängd).
- **"frågevektor från Redis"** betyder att resultatcachen hade gått ut men att frågans vektor fanns kvar. Programmet behövde då inte anropa AI-modellen. Vektorer sparas i 24 timmar.

Ställ samma fråga två gånger i rad för att se skillnaden.

---

### `history`

Visar de 10 senaste sökningarna, med den nyaste först. Redis sparar de 20 senaste.

```
> history
  2026-12-14 17:00:31  search: norrsken
  2026-12-14 16:59:50  vsearch: var kan man se norrsken
  2026-12-14 16:54:11  vsearch: stad byggd på vatten med många broar
```

---

### `stats`

Visar vad som finns i databasen och räknarna i Redis. Exempel (dina siffror blir andra):

```
> stats
MongoDB:
  dokument:            16
  chunks:              25
Redis-räknare:
  importerade dokument: 41
  importerade chunks:   72
  fulltextsökningar:    5
  vektorsökningar:      4
  hybridsökningar:      2
  cache: 3 träffar, 8 missar (27 % träffar)
```

Avsnittet **MongoDB** visar vad som finns i databasen *just nu*. **Redis-räknarna** räknar allt som hänt sedan start och lever kvar även efter `reset`. Därför kan "importerade dokument" vara högre än antalet dokument.

---

### `reset`

Tar bort alla dokument och chunks ur MongoDB och tömmer cachade sökresultat. Programmet frågar efter bekräftelse:

```
> reset
Detta tar bort alla dokument och chunks i MongoDB. Skriv 'ja' för att fortsätta: ja
[OK] Dokument och chunks borttagna, 3 cachade sökresultat tömda. Importera igen med 'import <sökväg>'.
```

**Använd när** du har ändrat chunkstorleken i `.env`, eller flyttat eller bytt namn på dokumentmappen. Annars känns filerna igen på sin hash och hoppas över.

---

### `check`

Kontrollerar att alla tre tjänsterna svarar. Kör det först om något verkar fel.

---

## 5. Förslag på arbetsgång och demo

```
check
import dokument/stader
import dokument/kantfall
search kanalerna
search kanalerna
vsearch stad byggd på vatten med många broar
vsearch var målade en konstnär ett berömt tak
hsearch var kan man se norrsken
history
stats
```

Visa sedan att ändrade filer upptäcks:
1. Öppna `dokument/kantfall/andras-under-demo.md` och ändra den sista raden.
2. Kör `import dokument/kantfall/andras-under-demo.md`. Filen ska visas som `[UPPDATERAD]`.

---

## 6. Dokumenten och kantfallen

```
dokument/
  stader/     15 städer – kunskapsbasen
  kantfall/   filer som visar felhanteringen
```

**Städerna** är grupperade efter tema, så att vektorsökningen har något att visa:

| Tema | Städer |
|---|---|
| Vatten och kanaler | Stockholm, Venedig, Amsterdam |
| Kallt och norrut | Kiruna, Reykjavik, Tromsø |
| Medeltid och murar | Visby, Dubrovnik, Carcassonne |
| Storstad och teknik | Tokyo, New York, Seoul |
| Värme, historia, höjd | Marrakech, Rom, La Paz |

**Kantfallen** visar felhanteringen:

| Fil | Förväntat utfall |
|---|---|
| `tom.txt` | `[HOPPAR ÖVER]` – filen är tom |
| `bild.png` | `[HOPPAR ÖVER]` – formatet stöds inte |
| `reykjavik-kopia.txt` | `[DUBBLETT]` – samma innehåll som `stader/reykjavik.txt` |
| `andras-under-demo.md` | `[NY]` första gången, `[UPPDATERAD]` efter att du ändrat i den |

Importera alltid `stader` före `kantfall`, annars finns inget original att jämföra kopian med.

Vill du lägga till egna dokument: spara dem som .txt eller .md med UTF-8-kodning i `dokument/stader/` och kör `import dokument/stader`.

---

## 7. Inställningar i .env

| Inställning | Standard | Betydelse |
|---|---|---|
| `MONGO_USER`, `MONGO_PASSWORD` | `admin`, – | Inloggning till MongoDB. Sätts när containern skapas första gången. |
| `MONGO_HOST`, `MONGO_PORT` | `localhost`, `27017` | Var MongoDB finns |
| `MONGO_DATABASE` | `nosqlsok` | Databasens namn |
| `REDIS_HOST`, `REDIS_PORT` | `localhost`, `6379` | Var Redis finns |
| `OLLAMA_URL` | `http://localhost:11434` | Var Ollama finns |
| `EMBEDDING_MODEL` | `bge-m3` | AI-modellen som skapar vektorer. Flerspråkig, klarar svenska. |
| `CACHE_TTL_SECONDS` | `300` | Hur länge sökresultat ligger kvar i Redis (sekunder) |
| `CHUNK_MAX_WORDS` | `220` | Max antal ord per chunk |
| `CHUNK_OVERLAP_WORDS` | `30` | Antal ord som upprepas i början av nästa chunk |
| `VECTOR_MIN_SCORE` | `0.75` | Lägsta likhet för att en träff ska visas med `vsearch`. `0` stänger av filtret. |

Starta om programmet efter ändringar. Efter ändrad chunkstorlek: kör `reset` och importera igen.

**Om chunkstorleken:** svensk text ger cirka 1,3–1,5 tokens per ord med `bge-m3`. 220 ord blir därför cirka 300–330 tokens, vilket ligger inom uppgiftens krav på 300–500 tokens. 30 ords överlapp motsvarar cirka 13 %. Vi testade även 150 ord: det gav mer precisa träffar på enskilda detaljer, men ligger under kravet.

---

## 8. Så fungerar programmet

### Ansvarsfördelning

| Tjänst | Används till |
|---|---|
| **MongoDB** | Beständig lagring: dokument, chunks och vektorer. Fulltextindex med svensk ordstamning och vektorindex. |
| **Redis** | Snabb, tillfällig data: cache med TTL, räknare (INCR), sökhistorik (LPUSH och LTRIM) |
| **Ollama** | Kör AI-modellen `bge-m3` lokalt och gör om text till vektorer med 1024 tal |

### Vad som händer vid import

1. Filen läses in och dess SHA-256-hash räknas fram.
2. Hashen jämförs med tidigare importer: ny, oförändrad, uppdaterad eller dubblett.
3. Texten delas upp i chunks vid meningsgränser, med överlapp.
4. Varje chunk skickas till Ollama och får en vektor.
5. Dokumentet sparas i samlingen `documents` och chunkarna med vektorer i samlingen `chunks`.
6. Cachade sökresultat i Redis töms.

### Vad som händer vid sökning

1. Frågan normaliseras (små bokstäver, extra mellanslag och skiljetecken i slutet tas bort).
2. Redis kontrolleras. Finns svaret där returneras det direkt (`CACHE HIT`).
3. Annars söker programmet i MongoDB. Vid vektorsökning hämtas först frågans vektor, från Redis om den finns, annars från Ollama.
4. Svaret sparas i Redis med TTL och sökningen läggs till i historiken.

### Data i MongoDB

| Samling | Innehåll |
|---|---|
| `documents` | En post per fil: sökväg, filnamn, hela innehållet, hash, antal chunks, tidsstämplar |
| `chunks` | En post per textbit: text, chunknummer, filnamn, referens till dokumentet, vektor |

### Nycklar i Redis

| Nyckel | Typ | Innehåll |
|---|---|---|
| `cache:search:<hash>` | sträng med TTL | Fulltextresultat som JSON |
| `cache:vsearch:<hash>` | sträng med TTL | Vektorresultat som JSON |
| `cache:hsearch:<hash>` | sträng med TTL | Hybridresultat som JSON |
| `cache:qvec:<hash>` | sträng, TTL 24 h | Frågans vektor |
| `history` | lista | De 20 senaste sökningarna |
| `stats:*` | räknare | Antal importer, sökningar, cacheträffar och cachemissar |

### Projektstruktur

```
src/main/java/se/grupp/nosqlsok/
  App.java                          Startpunkt, kopplar ihop alla delar
  cli/CommandLoop.java              Kommandotolken
  config/AppConfig.java             Läser .env
  db/MongoConnection.java           Anslutning till MongoDB
  db/RedisConnection.java           Anslutning till Redis
  embedding/OllamaEmbeddingClient   Hämtar vektorer från Ollama
  ingest/FileImporter.java          Import med hash- och dubblettkontroll
  ingest/Chunker.java               Delar upp text i chunks med överlapp
  ingest/Hasher.java                SHA-256
  ingest/ImportSummary.java         Resultatet av en import
  repository/DocumentRepository     Sparar och hämtar dokument och chunks
  search/FullTextSearch.java        Fulltextsökning
  search/VectorSearch.java          Vektorsökning och vektorindex
  search/HybridSearch.java          Sammanslagning med Reciprocal Rank Fusion
  search/SearchService.java         Cache, historik och räknare runt sökningarna
  search/Snippets.java              Utdrag ur texten
  cache/SearchCache.java            Cache i Redis
  cache/SearchHistory.java          Sökhistorik i Redis
```

---

## 9. Tester

Högerklicka på `src/test/java` i IntelliJ och välj **Run 'All Tests'**.

**Enhetstester** kräver inga databaser och går på någon sekund:

| Testklass | Testar |
|---|---|
| `ChunkerTest` | Storleksgräns, meningsgränser, överlapp, rubriker, att ingen text försvinner |
| `HasherTest` | SHA-256: kända värden, svenska tecken, att samma innehåll ger samma hash |
| `QueryNormalizationTest` | Att frågor som betyder samma sak får samma cachenyckel |
| `SnippetsTest` | Utdrag runt sökordet, även för böjda former och när frågan innehåller korta ord |
| `HybridSearchTest` | Sammanslagning av fulltext och vektor efter placering |

**Integrationstester** körs mot riktiga MongoDB, Redis och Ollama. Docker måste vara igång och `.env` finnas. De använder en egen testdatabas (`nosqlsok_test`) och Redis-databas 1, så dina importerade dokument och din cache påverkas inte. Är tjänsterna inte igång hoppas testerna över i stället för att misslyckas.

| Testklass | Testar |
|---|---|
| `FileImporterIntegrationTest` | Alla utfall vid import: ny, oförändrad, uppdaterad, dubblett, tom fil, format som inte stöds, saknad sökväg |
| `SearchCacheIntegrationTest` | Cache med TTL, att poster går ut, frågevektorer, tömning, historik |
| `SearchServiceIntegrationTest` | Fulltext-, vektor- och hybridsökning, cacheträffar, tröskelvärde, räknare |

Första körningen av `SearchServiceIntegrationTest` skapar ett vektorindex i testdatabasen och kan ta upp till en minut.

---

## 10. Felsökning

**`check` visar `[FEL] MongoDB: Exception authenticating`**
MongoDB-containern skapades utan rätt användare, oftast för att `docker compose up -d` kördes innan `.env` fanns. Kör från projektmappen:
```powershell
docker compose config | findstr MONGODB_INITDB
```
Visas ditt användarnamn och lösenord läser Compose `.env` korrekt. Skapa då om MongoDB:
```powershell
docker rm -f nosqlsok-mongodb
docker volume ls
docker volume rm <prefix>_mongo-config <prefix>_mongo-data <prefix>_mongot-data
docker compose up -d mongodb
```
`<prefix>` är namnet på projektmappen med små bokstäver, som `docker volume ls` visar. Ta **inte** bort `<prefix>_ollama-data`, då måste AI-modellen laddas ner igen.

**`check` visar `[FEL] Ollama`**
Modellen är inte nedladdad. Kör `docker compose exec ollama ollama pull bge-m3`.

**`no configuration file provided: not found`**
Terminalen står inte i projektmappen. Öppna terminalen i IntelliJ, som startar i rätt mapp, eller gå dit med `cd`.

**`mvn` känns inte igen**
Maven är inte installerat som eget kommando i Windows. Kör programmet och testerna från IntelliJ i stället.

**Alla filer blir `[DUBBLETT]` vid import**
Dokumentmappen har flyttats eller bytt namn. Programmet sparar hela sökvägen och känner igen innehållet på hashen. Kör `reset` och importera igen.

**En ändring syns inte i sökresultatet**
Svaret ligger kvar i cachen (`[CACHE HIT]`). Vänta ut TTL (5 minuter) eller ställ frågan lite annorlunda.

**Första `vsearch` tar lång tid**
Vektorindexet skapas, eller AI-modellen laddas in i minnet efter en stunds vila. Nästa sökning går snabbt.

**Röd text om SLF4J när programmet startar**
Bara en varning om loggning och inget fel. Den ska vara borta med nuvarande `pom.xml`. Klicka på **Reload All Maven Projects** om den syns.

---

## 11. Arbeta i Git

- `main` ska alltid gå att bygga och köra.
- Gör varje ny funktion i en egen branch, till exempel `feature/rag`, och slå ihop via pull request som någon annan i gruppen granskar.
- **Kontrollera alltid med `git status` före commit att `.env` inte är med.** Den innehåller lösenordet och ska stoppas av `.gitignore`.

```powershell
git checkout -b feature/min-funktion
git add .
git status
git commit -m "Beskrivning av ändringen"
git push -u origin feature/min-funktion
```
