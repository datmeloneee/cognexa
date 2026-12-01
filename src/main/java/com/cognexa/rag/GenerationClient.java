package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;

/** No database, search, credentials for Cognexa, or executable tools enter this boundary. */
public interface GenerationClient {
    Generation generate(Prompt prompt);
    String model();
    default boolean configured() { return true; }
}
