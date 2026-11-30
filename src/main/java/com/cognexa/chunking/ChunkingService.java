package com.cognexa.chunking;

import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.List;

/** Common, Unicode-safe chunking for messages and extracted document text. */
@Service
public class ChunkingService {
    public List<String> chunkText(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Empty text");
        List<String> chunks = new ArrayList<>();
        int start = 0;
        while (start < text.length()) {
            int end = text.offsetByCodePoints(start, Math.min(2000, text.codePointCount(start, text.length())));
            String part = text.substring(start, end);
            if (!part.isBlank()) chunks.add(part);
            start = end;
        }
        return List.copyOf(chunks);
    }

    public List<String> chunkDocument(String extractedText) {
        return chunkText(extractedText);
    }
}
