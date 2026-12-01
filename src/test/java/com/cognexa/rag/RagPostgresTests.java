package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;
import com.cognexa.shared.web.ApiException;
import com.cognexa.security.*;
import com.cognexa.dataaccess.repository.UserRepository;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@EnabledIfEnvironmentVariable(named="EMBEDDING_TEST_JDBC_URL",matches=".+/embedding_test")
@SpringBootTest(properties={"spring.datasource.driver-class-name=org.postgresql.Driver","spring.flyway.enabled=true",
        "spring.jpa.hibernate.ddl-auto=validate","app.embedding.enabled=false"})
@AutoConfigureMockMvc
class RagPostgresTests {
    @DynamicPropertySource static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url",()->System.getenv("EMBEDDING_TEST_JDBC_URL"));
        registry.add("spring.datasource.username",()->"embedding_test");
        registry.add("spring.datasource.password",()->"embedding_test_password");
    }
    @Autowired JdbcTemplate jdbc;
    @Autowired RagService service;
    @Autowired MockMvc mvc;
    @Autowired JwtTokenService tokens;
    @Autowired UserRepository users;
    @Autowired SemanticSearchRepository search;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean QueryEmbedder embedding;
    @MockitoBean GenerationClient generator;
    private UUID user,outsider,community,channel;

    @BeforeEach void setup() {
        assertThat(jdbc.queryForObject("SELECT current_database()",String.class)).isEqualTo("embedding_test");
        jdbc.execute("TRUNCATE users CASCADE");
        user=addUser("owner"); outsider=addUser("outsider");
        community=addCommunity("PUBLIC"); channel=addChannel(community);
        jdbc.update("INSERT INTO community_members(community_id,user_id,role) VALUES (?,?,'OWNER')",community,user);
        doReturn(vector()).when(embedding).embed(anyString());
        when(generator.model()).thenReturn("test-model"); when(generator.configured()).thenReturn(true);
        when(generator.generate(any())).thenReturn(answer());
    }

    @Test void endToEndStoresValidatedAnswerCitationsAndUsage() {
        UUID message=message(channel,"PostgreSQL подключается через JDBC",null);
        UUID chunk=chunk(message,"PostgreSQL подключается через JDBC",0);
        var result=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(result.outcome()).isEqualTo("ANSWER");
        assertThat(result.sources()).singleElement().satisfies(source->{
            assertThat(source.chunkId()).isEqualTo(chunk); assertThat(source.label()).isEqualTo("S1");
            assertThat(source.cited()).isTrue(); assertThat(source.url()).isEqualTo("/api/messages/"+message);
        });
        assertThat(result.inputTokens()).isEqualTo(100);
        assertThat(result.outputTokens()).isEqualTo(20);
        assertThat(result.usageReported()).isTrue();
        assertThat(service.get(user,result.id()).answer()).contains("[S1]");
        assertThatThrownBy(()->service.get(outsider,result.id())).isInstanceOf(ApiException.class);
        var captured=org.mockito.ArgumentCaptor.forClass(Prompt.class);
        verify(generator).generate(captured.capture());
        assertThat(captured.getValue().user()).contains("PostgreSQL",chunk.toString()).doesNotContain("embedding");
    }

    @Test void communitySearchSupportsSourcesFromMultipleChannelsAndDeduplicates() {
        UUID other=addChannel(community);
        chunk(message(channel,"first source",null),"first source",0);
        chunk(message(other,"second source",null),"second source",0);
        UUID duplicate=chunk(message(other,"first source",null),"first source",0);
        // Make the duplicate less relevant so tie-breaking by random UUID cannot change channel coverage.
        jdbc.update("UPDATE chunks SET embedding=CAST(? AS vector) WHERE id=?","[0.8,0.6,"+"0,".repeat(1021)+"0]",duplicate);
        var result=service.ask(user,ask(ScopeType.COMMUNITY,community));
        assertThat(result.sources()).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT channel_id IS NULL FROM ai_requests WHERE id=?",Boolean.class,result.id())).isTrue();
        assertThat(jdbc.queryForObject("SELECT count(DISTINCT channel_id) FROM ai_request_sources WHERE request_id=?",Integer.class,result.id())).isEqualTo(2);
    }

    @Test void threadSearchIncludesDescendantsButNotOtherThreadsOrDocuments() {
        UUID root=message(channel,"root",null); UUID reply=message(channel,"reply",root);
        UUID nested=message(channel,"nested",reply); UUID other=message(channel,"other",null);
        for (UUID id:List.of(root,reply,nested,other)) chunk(id,id.toString(),0);
        var result=service.ask(user,ask(ScopeType.THREAD,root));
        assertThat(result.sources()).extracting(SourceDto::messageId).containsExactlyInAnyOrder(root,reply,nested);
    }

    @Test void privateScopeIsDeniedBeforeAnyExternalCall() {
        jdbc.update("UPDATE communities SET visibility='PRIVATE' WHERE id=?",community);
        assertThatThrownBy(()->service.ask(outsider,ask(ScopeType.COMMUNITY,community)))
                .isInstanceOfSatisfying(ApiException.class,e->assertThat(e.getStatus().value()).isEqualTo(404));
        verifyNoInteractions(embedding);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM ai_requests",Integer.class)).isZero();
    }

    @Test void excludesDeletedOldVersionsWrongModelsAndUnrelatedChannels() {
        UUID deleted=message(channel,"deleted",null); chunk(deleted,"deleted",0);
        jdbc.update("UPDATE messages SET deleted_at=NOW() WHERE id=?",deleted);
        UUID stale=message(channel,"stale",null); chunk(stale,"stale",0);
        jdbc.update("UPDATE messages SET updated_at=NOW()+INTERVAL '1 minute' WHERE id=?",stale);
        UUID wrong=chunk(message(channel,"wrong model",null),"wrong model",0);
        jdbc.update("UPDATE chunks SET embedding_model='different-model' WHERE id=?",wrong);
        UUID far=chunk(message(channel,"opposite vector",null),"opposite vector",0);
        jdbc.update("UPDATE chunks SET embedding=CAST(? AS vector) WHERE id=?",literal(-1),far);
        UUID foreignChannel=addChannel(addCommunity("PUBLIC"));
        chunk(message(foreignChannel,"another community",null),"another community",0);
        var result=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(result.outcome()).isEqualTo("NO_CONTEXT"); assertThat(result.sources()).isEmpty();
        verify(generator,never()).generate(any());
    }

    @Test void stubReturnsSearchResultsWithoutPretendingToGenerateKnowledge() {
        chunk(message(channel,"source",null),"source",0);
        when(generator.configured()).thenReturn(false);
        when(generator.model()).thenReturn("stub");
        when(generator.generate(any())).thenAnswer(call->new StubGenerationClient().generate(call.getArgument(0)));
        var result=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(result.outcome()).isEqualTo("MODEL_NOT_CONFIGURED");
        assertThat(result.answer()).contains("пока не подключена");
        assertThat(result.sources()).hasSize(1); assertThat(result.usageReported()).isFalse();
    }

    @Test void unknownCitationFailsButUsageIsStillRecorded() {
        chunk(message(channel,"source",null),"source",0);
        when(generator.generate(any())).thenReturn(new Generation("{\"answer\":\"Ответ [S99]\",\"sourceIds\":[\"S99\"],\"insufficientContext\":false}",100,20,true));
        var result=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(result.status()).isEqualTo("FAILED"); assertThat(result.answer()).isNull();
        assertThat(result.errorCode()).isEqualTo("INVALID_GENERATION_RESPONSE");
        assertThat(result.inputTokens()).isEqualTo(100);
    }

    @Test void accessRevocationDuringGenerationDoesNotReturnAnAnswer() {
        chunk(message(channel,"private source",null),"private source",0);
        when(generator.generate(any())).thenAnswer(call->{
            jdbc.update("UPDATE communities SET visibility='PRIVATE' WHERE id=?",community);
            jdbc.update("DELETE FROM community_members WHERE community_id=? AND user_id=?",community,user);
            return answer();
        });
        assertThatThrownBy(()->service.ask(user,ask(ScopeType.CHANNEL,channel))).isInstanceOf(ApiException.class);
        assertThat(jdbc.queryForObject("SELECT status FROM ai_requests",String.class)).isEqualTo("FAILED");
        assertThat(jdbc.queryForObject("SELECT answer FROM ai_requests",String.class)).isNull();
    }

    @Test void sourceMutationDuringGenerationFailsAndHistoricalDeletionHidesTheOldAnswer() {
        UUID source=message(channel,"source",null); UUID chunk=chunk(source,"source",0);
        when(generator.generate(any())).thenAnswer(call->{ jdbc.update("UPDATE chunks SET content='changed' WHERE id=?",chunk); return answer(); });
        var failed=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(failed.status()).isEqualTo("FAILED"); assertThat(failed.errorCode()).isEqualTo("SOURCES_CHANGED");
        when(generator.generate(any())).thenReturn(answer());
        var completed=service.ask(user,ask(ScopeType.CHANNEL,channel));
        jdbc.update("DELETE FROM chunks WHERE id=?",chunk);
        var historical=service.get(user,completed.id());
        assertThat(historical.outcome()).isEqualTo("SOURCES_UNAVAILABLE");
        assertThat(historical.sources()).isEmpty(); assertThat(historical.answer()).doesNotContain("[S1]");
    }

    @Test void embeddingAndGenerationFailuresArePersisted() {
        when(embedding.embed(anyString())).thenThrow(new RagFailure("EMBEDDING_UNAVAILABLE"));
        var result=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(result.status()).isEqualTo("FAILED"); assertThat(result.errorCode()).isEqualTo("EMBEDDING_UNAVAILABLE");
        doReturn(vector()).when(embedding).embed(anyString());
        chunk(message(channel,"source",null),"source",0);
        when(generator.generate(any())).thenThrow(new RagFailure("GENERATION_RATE_LIMITED"));
        result=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(result.status()).isEqualTo("FAILED"); assertThat(result.errorCode()).isEqualTo("GENERATION_RATE_LIMITED");
    }

    @Test void httpRequiresJwtCsrfAndReturnsWorkingSourceLinks() throws Exception {
        UUID source=message(channel,"source",null); chunk(source,"source",0);
        mvc.perform(get("/api/ai/requests/"+UUID.randomUUID())).andExpect(status().isUnauthorized());
        Cookie jwt=new Cookie(AuthCookies.ACCESS_TOKEN,tokens.issue(users.findById(user).orElseThrow()));
        String body="{\"question\":\"test\",\"scopeType\":\"CHANNEL\",\"scopeId\":\""+channel+"\"}";
        mvc.perform(post("/api/ai/ask").cookie(jwt).contentType("application/json").content(body)).andExpect(status().isForbidden());
        var csrf=mvc.perform(get("/api/auth/csrf")).andReturn().getResponse();
        String token=JsonPath.read(csrf.getContentAsString(),"$.token");
        mvc.perform(post("/api/ai/ask").cookie(jwt,csrf.getCookie("cognexa_csrf")).header("X-XSRF-TOKEN",token)
                .contentType("application/json").content(body)).andExpect(status().isOk()).andExpect(jsonPath("$.outcome").value("ANSWER"));
        mvc.perform(get("/api/messages/"+source).cookie(jwt)).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(source.toString()));
    }

    @Test void documentSearchUsesTheMatchingChunkAndExcludesUnreadyDocuments() {
        UUID document=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO documents(id,channel_id,uploaded_by,filename,storage_key,mime_type,size_bytes,status,processed_at)
                VALUES (?,?,?,'guide.txt',?,'text/plain',100,'READY',NOW())
                """,document,channel,user,document.toString());
        jdbc.update("""
                INSERT INTO chunks(channel_id,document_id,chunk_index,content,embedding,embedding_model)
                VALUES (?,?,0,'irrelevant part',CAST(? AS vector),'@cf/qwen/qwen3-embedding-0.6b'),
                       (?,?,1,'matching document excerpt',CAST(? AS vector),'@cf/qwen/qwen3-embedding-0.6b')
                """,channel,document,literal(-1),channel,document,literal(1));
        var result=service.ask(user,ask(ScopeType.CHANNEL,channel));
        assertThat(result.sources()).singleElement().satisfies(s->{
            assertThat(s.documentId()).isEqualTo(document); assertThat(s.chunkIndex()).isEqualTo(1);
            assertThat(s.text()).isEqualTo("matching document excerpt");
            assertThat(s.url()).isEqualTo("/api/documents/"+document);
        });
        jdbc.update("UPDATE documents SET status='PROCESSING' WHERE id=?",document);
        var changed=service.get(user,result.id());
        assertThat(changed.outcome()).isEqualTo("SOURCES_UNAVAILABLE");
        assertThat(service.ask(user,ask(ScopeType.CHANNEL,channel)).outcome()).isEqualTo("NO_CONTEXT");
    }

    @Test void databaseSearchEnforcesPermissionsEvenWithoutScopeResolver() {
        chunk(message(channel,"private source",null),"private source",0);
        jdbc.update("UPDATE communities SET visibility='PRIVATE' WHERE id=?",community);
        var result=new TransactionTemplate(transactions).execute(status->search.search(outsider,
                new Scope(ScopeType.COMMUNITY,community,community,null),vector()));
        assertThat(result).isEmpty();
    }

    private AskRequest ask(ScopeType type,UUID id) { return new AskRequest("Как подключить PostgreSQL?",type,id); }
    private Generation answer() { return new Generation("{\"answer\":\"Ответ по источнику [S1]\",\"sourceIds\":[\"S1\"],\"insufficientContext\":false}",100,20,true); }
    private UUID addUser(String name) {
        UUID id=UUID.randomUUID(); jdbc.update("INSERT INTO users(id,username,email,password_hash) VALUES (?,?,?,'test')",id,name,name+"@example.com"); return id;
    }
    private UUID addCommunity(String visibility) {
        UUID id=UUID.randomUUID(); jdbc.update("INSERT INTO communities(id,name,created_by,visibility) VALUES (?,'test',?,?)",id,user,visibility); return id;
    }
    private UUID addChannel(UUID community) {
        UUID id=UUID.randomUUID(); jdbc.update("INSERT INTO channels(id,community_id,name,created_by) VALUES (?,?,?,?)",id,community,id.toString(),user); return id;
    }
    private UUID message(UUID channel,String text,UUID parent) {
        UUID id=UUID.randomUUID(); jdbc.update("INSERT INTO messages(id,channel_id,author_id,content,reply_to_id) VALUES (?,?,?,?,?)",id,channel,user,text,parent); return id;
    }
    private UUID chunk(UUID message,String text,int index) {
        UUID id=UUID.randomUUID(); jdbc.update("""
                INSERT INTO chunks(id,channel_id,message_id,content,embedding,embedding_model,chunk_index)
                SELECT ?,channel_id,id,?,CAST(? AS vector),'@cf/qwen/qwen3-embedding-0.6b',? FROM messages WHERE id=?
                """,id,text,literal(1),index,message); return id;
    }
    private float[] vector() { float[] values=new float[1024]; values[0]=1; return values; }
    private String literal(int first) { return "["+first+","+"0,".repeat(1022)+"0]"; }
}
