package com.cognexa.rag;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;

class ChatCompletionsClientTests {
    @Test void sendsPreparedTextAndParsesUsageWithoutProviderTools() throws Exception {
        var received=new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/chat/completions",exchange->{
            received.set(new String(exchange.getRequestBody().readAllBytes(),StandardCharsets.UTF_8));
            String body="""
                    {"choices":[{"finish_reason":"stop","message":{"content":"{\\"answer\\":\\"Ответ [S1]\\",\\"sourceIds\\":[\\"S1\\"],\\"insufficientContext\\":false}"}}],
                     "usage":{"prompt_tokens":100,"completion_tokens":20}}
                    """;
            byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200,bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.start();
        try {
            var props=RagComponentsTests.properties("openai-compatible","http://127.0.0.1:"+server.getAddress().getPort()+"/chat/completions","test-key");
            var json=JsonMapper.builder().build();
            var prompt=new ContextBuilder(props,json).build("question",List.of(RagComponentsTests.evidence("text",0.9)));
            var result=new ChatCompletionsClient(props,json).generate(prompt);
            assertThat(result.inputTokens()).isEqualTo(100);
            assertThat(result.outputTokens()).isEqualTo(20);
            assertThat(result.usageReported()).isTrue();
            new AnswerValidator(json).validate(result.content(),prompt);
            var request=json.readTree(received.get());
            assertThat(request.path("messages").get(0).path("role").stringValue()).isEqualTo("system");
            assertThat(request.path("messages").get(1).path("content").stringValue()).contains("S1");
            assertThat(request.has("tools")).isFalse();
            assertThat(received.get()).doesNotContain("test-key","jdbc:");
        } finally { server.stop(0); }
    }
}
