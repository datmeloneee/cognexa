package com.cognexa.rag;

import com.cognexa.rag.RagTypes.Evidence;
import java.util.List;

/** Extension point for future freshness, verification and expert reputation policies. */
public interface ResultRanker { List<Evidence> rank(List<Evidence> candidates); }
