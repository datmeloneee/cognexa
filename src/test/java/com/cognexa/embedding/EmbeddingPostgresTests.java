package com.cognexa.embedding;

import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.net.*;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.*;

/** Opt-in real PostgreSQL tests. Use only a disposable database named embedding_test. */
@EnabledIfEnvironmentVariable(named = "EMBEDDING_TEST_JDBC_URL", matches = ".+/embedding_test")
class EmbeddingPostgresTests {
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private EmbeddingJobs jobs;
    private EmbeddingWorker worker;
    private HttpServer server;
    private UUID message;
    private final AtomicInteger httpStatus = new AtomicInteger(200);
    private Runnable duringRequest = () -> {};

    @BeforeEach
    void setup() throws Exception {
        var ds = new DriverManagerDataSource(System.getenv("EMBEDDING_TEST_JDBC_URL"), "embedding_test", "embedding_test_password");
        jdbc = new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT current_database()", String.class)).isEqualTo("embedding_test");
        Flyway.configure().dataSource(ds).load().migrate();
        jdbc.execute("TRUNCATE users CASCADE");
        var manager = new DataSourceTransactionManager(ds);
        tx = new TransactionTemplate(manager);
        var properties = new EmbeddingProperties(true, "test-account", "test-token", "@cf/qwen/qwen3-embedding-0.6b", Duration.ofSeconds(2), 3);
        jobs = new EmbeddingJobs(jdbc, properties);
        UUID user = UUID.randomUUID(), community = UUID.randomUUID(), channel = UUID.randomUUID();
        message = UUID.randomUUID();
        jdbc.update("INSERT INTO users(id,username,email,password_hash) VALUES (?,'test','test@example.com','test')", user);
        jdbc.update("INSERT INTO communities(id,name,created_by) VALUES (?,'test',?)", community, user);
        jdbc.update("INSERT INTO channels(id,community_id,name,created_by) VALUES (?,?,'test',?)", channel, community, user);
        jdbc.update("INSERT INTO messages(id,channel_id,author_id,content) VALUES (?,?,?,?)", message, channel, user, "Текст ".repeat(500));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/embeddings", exchange -> {
            var request = JsonMapper.builder().build().readTree(exchange.getRequestBody().readAllBytes());
            StringBuilder response = new StringBuilder("{\"data\":[");
            int count = request.path("input").size();
            for (int i = 0; i < count; i++) {
                if (i > 0) response.append(',');
                response.append("{\"index\":").append(i).append(",\"embedding\":")
                        .append(CloudflareEmbeddingClientTests.vector(i + 1)).append('}');
            }
            response.append("]}");
            duringRequest.run();
            byte[] body = response.toString().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(httpStatus.get(), body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        var client = new CloudflareEmbeddingClient(HttpClient.newHttpClient(),
                URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/embeddings"),
                "test-token", Duration.ofSeconds(2), JsonMapper.builder().build());
        worker = new EmbeddingWorker(jdbc, manager, client, properties);
    }

    @AfterEach void stop() { if (server != null) server.stop(0); }

    @Test
    void persistsPgvectorChunksAndJobsAreIdempotent() {
        tx.executeWithoutResult(s -> { jobs.enqueue(message); jobs.enqueue(message); });
        assertThat(worker.processOne()).isTrue();
        assertThat(status()).isEqualTo("COMPLETED");
        assertThat(jdbc.queryForList("SELECT vector_dims(embedding) FROM chunks", Integer.class)).containsExactly(1024, 1024);
        assertThat(jdbc.queryForObject("SELECT string_agg(content, '' ORDER BY chunk_index) FROM chunks", String.class))
                .isEqualTo("Текст ".repeat(500));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chunks WHERE embedding_model = '@cf/qwen/qwen3-embedding-0.6b' AND metadata->>'provider' = 'cloudflare'", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT embedding <=> embedding FROM chunks LIMIT 1", Double.class)).isZero();
        jobs.enqueue(message);
        assertThat(worker.processOne()).isFalse();
        tx.executeWithoutResult(s -> { jdbc.update("UPDATE messages SET deleted_at=NOW() WHERE id=?", message); jobs.remove(message); });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chunks", Integer.class)).isZero();
    }

    @Test
    void enqueueRollsBackWithSourceTransaction() {
        tx.executeWithoutResult(s -> { jobs.enqueue(message); s.setRollbackOnly(); });
        assertThat(worker.processOne()).isFalse();
    }

    @Test
    void retriesTransientErrorsButStopsAtLimitAndRejectsPermanentErrors() {
        jobs.enqueue(message);
        httpStatus.set(429);
        for (int i = 0; i < 3; i++) {
            assertThat(worker.processOne()).isTrue();
            assertThat(status()).isEqualTo(i < 2 ? "PENDING" : "FAILED");
            jdbc.update("UPDATE embedding_jobs SET next_attempt_at = NOW() - INTERVAL '1 second'");
        }
        assertThat(worker.processOne()).isFalse();
        jdbc.update("UPDATE embedding_jobs SET status='PENDING', attempts=0");
        httpStatus.set(401);
        worker.processOne();
        assertThat(status()).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chunks", Integer.class)).isZero();
    }

    @Test
    void deletionDuringHttpRequestCannotResurrectEmbeddings() {
        jobs.enqueue(message);
        duringRequest = () -> tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE messages SET deleted_at=NOW() WHERE id=?", message);
            jobs.remove(message);
        });
        worker.processOne();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chunks", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM embedding_jobs", Integer.class)).isZero();
    }

    @Test
    void staleWorkerCannotCompleteAnotherWorkersLease() {
        jobs.enqueue(message);
        duringRequest = () -> jdbc.update("UPDATE embedding_jobs SET claim_token=? WHERE message_id=?", UUID.randomUUID(), message);
        worker.processOne();
        assertThat(status()).isEqualTo("PROCESSING");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM chunks", Integer.class)).isZero();
        duringRequest = () -> {};
        jdbc.update("UPDATE embedding_jobs SET locked_until=NOW() - INTERVAL '1 second'");
        worker.processOne();
        assertThat(status()).isEqualTo("COMPLETED");
    }

    private String status() {
        return jdbc.queryForObject("SELECT status FROM embedding_jobs WHERE message_id=?", String.class, message);
    }
}
