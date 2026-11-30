package com.cognexa.embedding;

import com.cognexa.message.MessageService;
import com.cognexa.message.dto.PostMessageRequest;
import com.cognexa.document.*;
import com.cognexa.security.*;
import com.cognexa.dataaccess.repository.UserRepository;
import com.sun.net.httpserver.HttpServer;
import com.jayway.jsonpath.JsonPath;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import jakarta.servlet.http.Cookie;
import java.net.*;
import java.net.http.HttpClient;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import tools.jackson.databind.json.JsonMapper;
import java.util.concurrent.atomic.AtomicInteger;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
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
@AutoConfigureMockMvc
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
    @Autowired DocumentService documents;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenService tokens;
    @Autowired UserRepository users;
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

    @Test void documentUploadBatchesEmbeddingsAndCascadesOnDelete() throws Exception {
        String text = "abc ".repeat(14000);
        var document = documents.upload(user, channel, file("report.txt", text));
        assertThat(document.status()).isEqualTo("UPLOADED");
        assertThat(documents.download(user, document.id()).content()).isEqualTo(text.getBytes(StandardCharsets.UTF_8));
        var requests = new AtomicInteger();
        try (var stub = new EmbeddingStub(requests, () -> {})) {
            assertThat(stub.worker.processOne()).isTrue();
        }
        assertThat(requests.get()).isEqualTo(2);
        assertThat(documents.get(user, document.id()).status()).isEqualTo("READY");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chunks WHERE document_id=? AND message_id IS NULL AND vector_dims(embedding)=1024", Integer.class, document.id())).isEqualTo(28);
        documents.delete(user, document.id());
        assertThat(count("document_contents")).isZero();
        assertThat(count("embedding_jobs")).isZero();
        assertThat(count("chunks")).isZero();
    }

    @Test void malformedDocumentsFailAndCanBeRetriedWithoutDuplicateJobs() throws Exception {
        var document = documents.upload(user, channel, file("bad.pdf", "not a PDF"));
        var requests = new AtomicInteger();
        try (var stub = new EmbeddingStub(requests, () -> {})) { stub.worker.processOne(); }
        assertThat(requests.get()).isZero();
        assertThat(documents.get(user, document.id()).status()).isEqualTo("FAILED");
        assertThat(count("chunks")).isZero();
        assertThat(documents.retry(user, document.id()).status()).isEqualTo("UPLOADED");
        assertThat(count("embedding_jobs")).isEqualTo(1);
    }

    @Test void documentDeletionDuringVectorizationCannotResurrectItsData() throws Exception {
        var document = documents.upload(user, channel, file("delete.md", "Document text"));
        try (var stub = new EmbeddingStub(new AtomicInteger(), () -> documents.delete(user, document.id()))) {
            stub.worker.processOne();
        }
        assertThat(count("documents")).isZero();
        assertThat(count("chunks")).isZero();
        assertThat(count("embedding_jobs")).isZero();
    }

    @Test void multipartApiEnforcesCsrfMembershipAndPrivateVisibility() throws Exception {
        Cookie cookie = new Cookie(AuthCookies.ACCESS_TOKEN, tokens.issue(users.findById(user).orElseThrow()));
        String path = "/api/channels/" + channel + "/documents";
        mvc.perform(multipart(path).file(file("a.txt", "text"))).andExpect(status().isForbidden());
        mvc.perform(multipart(path).file(file("a.txt", "text")).cookie(cookie)).andExpect(status().isForbidden());
        var csrf = mvc.perform(get("/api/auth/csrf")).andReturn().getResponse();
        String token = JsonPath.read(csrf.getContentAsString(), "$.token");
        mvc.perform(multipart(path).file(file("a.txt", "text")).cookie(cookie, csrf.getCookie("cognexa_csrf"))
                .header("X-XSRF-TOKEN", token)).andExpect(status().isAccepted());
        var document = documents.list(user, channel, 0, 50).getFirst();
        UUID outsider = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,email,password_hash) VALUES (?,'outsider','outsider@example.com','test')", outsider);
        Cookie outsiderCookie = new Cookie(AuthCookies.ACCESS_TOKEN, tokens.issue(users.findById(outsider).orElseThrow()));
        mvc.perform(get("/api/documents/" + document.id()).cookie(outsiderCookie)).andExpect(status().isOk());
        mvc.perform(multipart(path).file(file("a.txt", "text")).cookie(outsiderCookie, csrf.getCookie("cognexa_csrf"))
                .header("X-XSRF-TOKEN", token)).andExpect(status().isForbidden());
        jdbc.update("UPDATE communities SET visibility='PRIVATE'");
        mvc.perform(get("/api/documents/" + document.id() + "/download").cookie(outsiderCookie)).andExpect(status().isNotFound());
        mvc.perform(multipart(path).file(file("a.txt", "text")).cookie(outsiderCookie, csrf.getCookie("cognexa_csrf"))
                .header("X-XSRF-TOKEN", token)).andExpect(status().isNotFound());
        mvc.perform(get("/api/documents/" + document.id() + "/download").cookie(cookie))
                .andExpect(status().isOk()).andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test void documentBytesAndJobRollbackTogether() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            documents.upload(user, channel, file("rollback.txt", "text"));
            assertThat(count("document_contents")).isEqualTo(1);
            assertThat(count("embedding_jobs")).isEqualTo(1);
            status.setRollbackOnly();
        });
        assertThat(count("documents")).isZero();
        assertThat(count("document_contents")).isZero();
        assertThat(count("embedding_jobs")).isZero();
    }

    @Test void transientDocumentFailureEventuallyFailsAndManualRetryCanSucceed() throws Exception {
        var document = documents.upload(user, channel, file("retry.txt", "text"));
        try (var stub = new EmbeddingStub(new AtomicInteger(), () -> {}, 503)) {
            for (int i = 0; i < 3; i++) {
                stub.worker.processOne();
                assertThat(documents.get(user, document.id()).status()).isEqualTo(i < 2 ? "UPLOADED" : "FAILED");
                jdbc.update("UPDATE embedding_jobs SET next_attempt_at=NOW()-INTERVAL '1 second'");
            }
        }
        documents.retry(user, document.id());
        try (var stub = new EmbeddingStub(new AtomicInteger(), () -> {})) { stub.worker.processOne(); }
        assertThat(documents.get(user, document.id()).status()).isEqualTo("READY");
        assertThat(count("chunks")).isEqualTo(1);
    }

    private MockMultipartFile file(String name, String text) {
        return new MockMultipartFile("file", name, "application/octet-stream", text.getBytes(StandardCharsets.UTF_8));
    }

    private class EmbeddingStub implements AutoCloseable {
        final HttpServer server;
        final EmbeddingWorker worker;
        EmbeddingStub(AtomicInteger requests, Runnable duringRequest) throws Exception {
            this(requests, duringRequest, 200);
        }
        EmbeddingStub(AtomicInteger requests, Runnable duringRequest, int httpStatus) throws Exception {
            server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
            server.createContext("/embeddings", exchange -> {
                var request = JsonMapper.builder().build().readTree(exchange.getRequestBody().readAllBytes());
                int count = request.path("input").size(); requests.incrementAndGet();
                StringBuilder body = new StringBuilder("{\"data\":[");
                for (int i = 0; i < count; i++) {
                    if (i > 0) body.append(',');
                    body.append("{\"index\":").append(i).append(",\"embedding\":")
                            .append(CloudflareEmbeddingClientTests.vector(1)).append('}');
                }
                body.append("]}"); duringRequest.run();
                byte[] response = body.toString().getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(httpStatus, response.length); exchange.getResponseBody().write(response); exchange.close();
            });
            server.start();
            var client = new CloudflareEmbeddingClient(HttpClient.newHttpClient(),
                    URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/embeddings"),
                    "test-token", Duration.ofSeconds(2), JsonMapper.builder().build());
            var properties = new EmbeddingProperties(true, "test-account", "test-token", "test-model", Duration.ofSeconds(2), 3);
            worker = new EmbeddingWorker(jdbc, transactions, client, properties);
        }
        @Override public void close() { server.stop(0); }
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT count(*) FROM " + table, Integer.class);
    }
}
