package com.cognexa.rag;

import com.cognexa.rag.RagTypes.Evidence;
import org.springframework.stereotype.Component;
import java.util.*;

@Component
public class CosineResultRanker implements ResultRanker {
    private final RagProperties properties;
    public CosineResultRanker(RagProperties properties) { this.properties=properties; }
    @Override public List<Evidence> rank(List<Evidence> candidates) {
        Set<String> seen = new HashSet<>();
        return candidates.stream().filter(e->Double.isFinite(e.similarity()) && e.similarity()>=properties.minSimilarity())
                .sorted(Comparator.comparingDouble(Evidence::similarity).reversed().thenComparing(Evidence::chunkId))
                .filter(e->seen.add(e.content().strip().replaceAll("\\s+"," ")))
                .limit(properties.contextK()).toList();
    }
}
