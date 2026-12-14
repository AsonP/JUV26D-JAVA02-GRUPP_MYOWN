package se.grupp.nosqlsok.search;

import java.util.Locale;

/**
 * Skapar korta utdrag ur en chunk för att visa i sökresultatet.
 */
final class Snippets {

    private static final int LENGTH = 180;

    private Snippets() {
    }

    /** Utdrag runt det första sökordet som hittas i texten. */
    static String around(String text, String query) {
        String lower = text.toLowerCase(Locale.ROOT);
        int position = -1;
        for (String word : query.toLowerCase(Locale.ROOT).split("\\s+")) {
            if (word.length() < 3) {
                continue;
            }
            // Prova allt kortare ordstammar: "kanalerna" → "kanalern" → … → "kanal"
            int minLength = Math.min(word.length(), 4);
            for (int length = word.length(); length >= minLength; length--) {
                int found = lower.indexOf(word.substring(0, length));
                if (found >= 0) {
                    if (position < 0 || found < position) {
                        position = found;
                    }
                    break;
                }
            }
        }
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
}
