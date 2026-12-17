package se.grupp.nosqlsok.search;

import java.util.Arrays;
import java.util.Locale;

/**
 * Skapar korta utdrag ur en chunk för att visa i sökresultatet.
 */
final class Snippets {

    private static final int LENGTH = 180;
    private static final int MIN_WORD_LENGTH = 4;

    private Snippets() {
    }

    /**
     * Utdrag runt det viktigaste sökordet som hittas i texten.
     *
     * Orden i frågan prövas från längst till kortast, eftersom långa ord som
     * "norrsken" säger mer om frågan än korta ord som "var", "kan" och "se".
     * För varje ord prövas allt kortare ordstammar, så att "kanalerna" hittar "kanal".
     */
    static String around(String text, String query) {
        String lower = text.toLowerCase(Locale.ROOT);
        int position = findPosition(lower, query.toLowerCase(Locale.ROOT));
        if (position < 0) {
            return start(text);
        }

        int from = Math.max(0, position - 60);
        int to = Math.min(text.length(), from + LENGTH);
        if (from > 0) {
            int space = text.indexOf(' ', from);
            if (space >= 0 && space < position) {
                from = space + 1;
            }
        }
        if (to < text.length()) {
            int space = text.lastIndexOf(' ', to);
            if (space > position) {
                to = space;
            }
        }
        return (from > 0 ? "…" : "") + text.substring(from, to).strip() + (to < text.length() ? "…" : "");
    }

    /** Utdrag från början av texten. */
    static String start(String text) {
        if (text.length() <= LENGTH) {
            return text;
        }
        int space = text.lastIndexOf(' ', LENGTH);
        return text.substring(0, space > 0 ? space : LENGTH) + "…";
    }

    /** Position för det längsta sökord (eller dess stam) som finns i texten, annars -1. */
    private static int findPosition(String lowerText, String lowerQuery) {
        String[] words = lowerQuery.split("\\s+");
        Arrays.sort(words, (a, b) -> b.length() - a.length());

        for (String word : words) {
            if (word.length() < MIN_WORD_LENGTH) {
                continue;
            }
            // Prova allt kortare ordstammar: "kanalerna" → "kanalern" → … → "kanal"
            for (int length = word.length(); length >= MIN_WORD_LENGTH; length--) {
                int found = lowerText.indexOf(word.substring(0, length));
                if (found >= 0) {
                    return found;
                }
            }
        }
        return -1;
    }
}
