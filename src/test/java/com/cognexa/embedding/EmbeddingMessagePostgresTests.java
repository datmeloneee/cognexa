package com.cognexa.embedding;

import com.cognexa.message.MessageService;
import com.cognexa.message.dto.PostMessageRequest;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

import static org.assertj.core.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_JDBC_URL", matches = ".+/embedding_test")
@SpringBootTest(properties = {
        "spring.datasource.driver-class-name=org.postgresql.Driver", "spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate", "app.embedding.enabled=true",
        "app.embedding.account-id=test-account", "app.embedding.api-token=test-token",
        "app.embedding.initial-delay=3600000"})
class EmbeddingMessagePostgresTests {
    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("EMBEDDING_TEST_JDBC_URL"));
        registry.add("spring.datasource.username", () -> "embedding_test");
        registry.add("spring.datasource.password", () -> "embedding_test_password");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired MessageService messages;
    @Autowired PlatformTransactionManager transactions;
    private UUID user;
    private UUID channel;

    @BeforeEach void setup() {
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).isEqualTo("embedding_test");
        jdbc.execute("TRUNCATE users CASCADE");
        user = UUID.randomUUID();
        channel = UUID.randomUUID();
        UUID community = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,email,password_hash) VALUES (?,'source','source@example.com','test')", user);
        jdbc.update("INSERT INTO communities(id,name,created_by) VALUES (?,'test',?)", community, user);
        jdbc.update("INSERT INTO community_members(community_id,user_id,role) VALUES (?,?,'OWNER')", community, user);
        jdbc.update("INSERT INTO channels(id,community_id,name,created_by) VALUES (?,?,'test',?)", channel, community, user);
    }

    @Test void sourceAndJobCommitAndRollbackTogetherWithJpa() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            messages.post(user, channel, new PostMessageRequest("Rollback text", null));
            assertThat(count("embedding_jobs")).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(count("messages")).isZero();
        assertThat(count("embedding_jobs")).isZero();
        var message = messages.post(user, channel, new PostMessageRequest("Committed text", null));
        assertThat(jdbc.queryForObject("SELECT message_id FROM embedding_jobs", UUID.class)).isEqualTo(message.id());
    }

    @Test void softDeletionRemovesVectorsAndJobInSameTransaction() {
        var message = messages.post(user, channel, new PostMessageRequest("Delete text", null));
        jdbc.update("INSERT INTO chunks(channel_id,message_id,content,embedding,embedding_model) VALUES (?,?,?,CAST(? AS vector),'test')",
                channel, message.id(), "Delete text", CloudflareEmbeddingClientTests.vector(1));
        messages.delete(user, message.id());
        assertThat(count("embedding_jobs")).isZero();
        assertThat(count("chunks")).isZero();
        assertThat(jdbc.queryForObject("SELECT deleted_at IS NOT NULL FROM messages", Boolean.class)).isTrue();
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
