package com.cognexa.embedding;

import java.util.ArrayList;
import java.util.List;

public final class TextChunks {
    private TextChunks() {}

    public static List<String> split(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Empty embedding input");
        List<String> result = new ArrayList<>();
        int start = 0;
        // At most 8000 UTF-8 bytes per chunk; do not cut a Unicode surrogate pair.
        while (start < text.length()) {
            int remaining = text.codePointCount(start, text.length());
            int end = text.offsetByCodePoints(start, Math.min(2000, remaining));
            result.add(text.substring(start, end));
            start = end;
        }
        return List.copyOf(result);
    }
}
