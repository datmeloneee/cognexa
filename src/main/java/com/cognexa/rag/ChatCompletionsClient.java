package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;
import tools.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.io.IOException;

public class ChatCompletionsClient implements GenerationClient {
    private final RagProperties properties;
    private final ObjectMapper json;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NEVER).build();
    public ChatCompletionsClient(RagProperties properties, ObjectMapper json) { this.properties=properties; this.json=json; }
    @Override public String model() { return properties.model(); }

    @Override public Generation generate(Prompt prompt) {
        var payload = Map.of("model",model(),"stream",false,"max_tokens",properties.maxOutputTokens(),
                "response_format",Map.of("type","json_object"),"messages",List.of(
                        Map.of("role","system","content",prompt.system()),Map.of("role","user","content",prompt.user())));
        var request = HttpRequest.newBuilder(URI.create(properties.endpoint())).timeout(properties.timeout())
                .header("Authorization","Bearer "+properties.apiKey()).header("Content-Type","application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload))).build();
        try {
            var response = http.send(request,HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode()==429) throw new RagFailure("GENERATION_RATE_LIMITED");
            if (response.statusCode()<200 || response.statusCode()>=300) throw new RagFailure("GENERATION_UNAVAILABLE");
            if (response.body().length>1_000_000) throw new RagFailure("INVALID_GENERATION_RESPONSE");
            var root=json.readTree(response.body());
            var choices=root.path("choices");
            if (!choices.isArray() || choices.size()!=1) throw new RagFailure("INVALID_GENERATION_RESPONSE");
            var choice=choices.get(0);
            if (!"stop".equals(choice.path("finish_reason").stringValue())) throw new RagFailure("INCOMPLETE_GENERATION_RESPONSE");
            var content=choice.path("message").path("content");
            if (!content.isString() || content.stringValue().length()>20000) throw new RagFailure("INVALID_GENERATION_RESPONSE");
            var usage=root.path("usage");
            boolean reported=!usage.isMissingNode() && !usage.isNull();
            int input=0,output=0;
            if (reported) {
                var in=usage.path("prompt_tokens"); var out=usage.path("completion_tokens");
                if (!in.isIntegralNumber() || !out.isIntegralNumber() || !in.canConvertToInt() || !out.canConvertToInt()
                        || in.intValue()<0 || out.intValue()<0) throw new RagFailure("INVALID_GENERATION_RESPONSE");
                input=in.intValue(); output=out.intValue();
            }
            return new Generation(content.stringValue(),input,output,reported);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); throw new RagFailure("GENERATION_INTERRUPTED");
        } catch (IOException e) { throw new RagFailure("GENERATION_UNAVAILABLE"); }
        catch (tools.jackson.core.JacksonException e) { throw new RagFailure("INVALID_GENERATION_RESPONSE"); }
    }
}
