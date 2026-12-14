package se.grupp.nosqlsok.search;

/**
 * En sökträff: vilken fil och chunk, hur bra den matchade och ett utdrag ur texten.
 */
public record SearchHit(String fileName, int chunkIndex, double score, String snippet) {
}
