package com.cognexa.rag;

import com.cognexa.embedding.*;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import java.util.List;

@Component
class CloudflareQueryEmbedder implements QueryEmbedder {
    private final ObjectProvider<CloudflareEmbeddingClient> client;
    private final EmbeddingProperties properties;
    CloudflareQueryEmbedder(ObjectProvider<CloudflareEmbeddingClient> client,EmbeddingProperties properties) {
        this.client=client; this.properties=properties;
    }
    @Override public float[] embed(String question) {
        var api=client.getIfAvailable();
        if (!properties.enabled() || api==null) throw new RagFailure("EMBEDDING_DISABLED");
        try { return api.embed(properties.model(),List.of(question)).getFirst(); }
        catch (EmbeddingFailure e) {
            throw new RagFailure("CLOUDFLARE_HTTP_429".equals(e.getMessage()) ? "EMBEDDING_RATE_LIMITED" : "EMBEDDING_UNAVAILABLE");
        }
    }
}
