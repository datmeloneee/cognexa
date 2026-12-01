package com.cognexa.rag;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import java.net.URI;
import java.time.Duration;

@ConfigurationProperties("app.rag")
public record RagProperties(@DefaultValue("30") int candidateK, @DefaultValue("6") int contextK,
        @DefaultValue("0.3") double minSimilarity, @DefaultValue("8192") int contextWindowTokens,
        @DefaultValue("1024") int maxOutputTokens, @DefaultValue("stub") String provider,
        @DefaultValue("") String endpoint, @DefaultValue("") String apiKey,
        @DefaultValue("") String model, @DefaultValue("30s") Duration timeout) {
    public RagProperties {
        if (candidateK<1 || candidateK>100 || contextK<1 || contextK>candidateK
                || !Double.isFinite(minSimilarity) || minSimilarity<0 || minSimilarity>1
                || contextWindowTokens<2048 || contextWindowTokens>131072
                || maxOutputTokens<128 || maxOutputTokens>=contextWindowTokens/2
                || timeout==null || timeout.isNegative() || timeout.isZero() || timeout.toSeconds()>60)
            throw new IllegalArgumentException("Invalid RAG limits");
        if (!"stub".equals(provider) && !"openai-compatible".equals(provider))
            throw new IllegalArgumentException("RAG provider must be stub or openai-compatible");
        if ("openai-compatible".equals(provider)) {
            URI uri = URI.create(endpoint);
            boolean local = "http".equals(uri.getScheme()) && SetHolder.LOCAL.contains(uri.getHost());
            if ((!"https".equals(uri.getScheme()) && !local) || uri.getHost()==null || uri.getUserInfo()!=null
                    || uri.getQuery()!=null || uri.getFragment()!=null || apiKey.isBlank() || model.isBlank() || model.length()>100)
                throw new IllegalArgumentException("Configure a safe endpoint, model and API key for generation");
        }
    }
    @Override public String toString() { return "RagProperties[provider="+provider+"]"; }
    private static class SetHolder { static final java.util.Set<String> LOCAL = java.util.Set.of("localhost","127.0.0.1","[::1]"); }
}
