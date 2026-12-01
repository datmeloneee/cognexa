package com.cognexa.rag;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.*;
import tools.jackson.databind.ObjectMapper;

@Configuration
@EnableConfigurationProperties(RagProperties.class)
class RagConfiguration {
    @Bean GenerationClient generationClient(RagProperties properties, ObjectMapper json) {
        return "stub".equals(properties.provider()) ? new StubGenerationClient() : new ChatCompletionsClient(properties,json);
    }
}
