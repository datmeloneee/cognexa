package com.cognexa.rag;

public class RagFailure extends RuntimeException {
    public RagFailure(String code) { super(code); }
}
