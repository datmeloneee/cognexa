package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;

public class StubGenerationClient implements GenerationClient {
    @Override public Generation generate(Prompt prompt) {
        return new Generation("""
                {"answer":"Материалы найдены, но генеративная модель пока не подключена. Ниже приведены результаты поиска, а не подтверждённый ответ ИИ.",
                 "sourceIds":[],"insufficientContext":true}
                """,0,0,false);
    }
    @Override public String model() { return "stub"; }
    @Override public boolean configured() { return false; }
}
