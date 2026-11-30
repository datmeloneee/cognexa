package com.cognexa.embedding;

/** Only sanitized codes, never provider bodies (which may contain credentials or source text). */
public class EmbeddingFailure extends RuntimeException {
    private final boolean retryable;

    public EmbeddingFailure(String code, boolean retryable) {
        super(code);
        this.retryable = retryable;
    }

    public boolean retryable() { return retryable; }
}
