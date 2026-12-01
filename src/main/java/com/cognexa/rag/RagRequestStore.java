package com.cognexa.rag;

import com.cognexa.rag.RagTypes.*;
import com.cognexa.shared.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

/** Called only within the orchestrator's short transactions. */
@Repository
public class RagRequestStore {
    private final JdbcTemplate jdbc;
    public RagRequestStore(JdbcTemplate jdbc) { this.jdbc=jdbc; }

    public UUID create(UUID user,Scope scope,String question,String model) {
        UUID id=UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ai_requests(id,user_id,channel_id,community_id,scope_type,scope_id,question,model,status)
                VALUES (?,?,?,?,?,?,?,?,'PROCESSING')
                """,id,user,scope.channelId(),scope.communityId(),scope.type().name(),scope.id(),question,model);
        return id;
    }

    public void saveContext(UUID id,Prompt prompt) {
        jdbc.update("UPDATE ai_requests SET estimated_input_tokens=? WHERE id=?",prompt.estimatedTokens(),id);
        for (int i=0;i<prompt.sources().size();i++) {
            var source=prompt.sources().get(i); var e=source.evidence();
            jdbc.update("""
                    INSERT INTO ai_request_sources(request_id,chunk_id,channel_id,similarity,rank,source_label,context_text,content_hash)
                    VALUES (?,?,?,?,?,?,?,?)
                    """,id,e.chunkId(),e.channelId(),e.similarity(),i+1,source.label(),source.text(),hash(e.content()));
        }
    }

    public void complete(UUID id,String answer,String outcome,Set<String> cited,Generation generation,long elapsed) {
        jdbc.update("""
                UPDATE ai_requests SET status='COMPLETED',answer=?,outcome=?,input_tokens=?,output_tokens=?,
                    usage_reported=?,reserved_tokens=0,latency_ms=?,completed_at=NOW() WHERE id=?
                """,answer,outcome,generation.inputTokens(),generation.outputTokens(),generation.usageReported(),millis(elapsed),id);
        for (String label:cited) jdbc.update("UPDATE ai_request_sources SET cited=TRUE WHERE request_id=? AND source_label=?",id,label);
    }

    public void fail(UUID id,String code,long elapsed,Generation generation) {
        jdbc.update("""
                UPDATE ai_requests SET status='FAILED',answer=NULL,outcome=NULL,error_message=?,reserved_tokens=0,
                    latency_ms=?,input_tokens=?,output_tokens=?,usage_reported=?,completed_at=NOW() WHERE id=?
                """,code,millis(elapsed),generation.inputTokens(),generation.outputTokens(),generation.usageReported(),id);
    }

    public Stored find(UUID user,UUID id) {
        var rows=jdbc.query("SELECT * FROM ai_requests WHERE id=? AND user_id=?",(rs,n)->new Stored(
                id,new Scope(ScopeType.valueOf(rs.getString("scope_type")),rs.getObject("scope_id",UUID.class),
                rs.getObject("community_id",UUID.class),rs.getObject("channel_id",UUID.class)),
                rs.getString("question"),rs.getString("model"),rs.getString("status"),rs.getString("answer"),rs.getString("outcome"),
                rs.getInt("input_tokens"),rs.getInt("output_tokens"),rs.getInt("estimated_input_tokens"),
                rs.getBoolean("usage_reported"),rs.getString("error_message")),id,user);
        if (rows.isEmpty()) throw ApiException.notFound();
        return rows.getFirst();
    }

    public List<SavedSource> sources(UUID id) {
        return jdbc.query("SELECT * FROM ai_request_sources WHERE request_id=? ORDER BY rank",(rs,n)->new SavedSource(
                rs.getString("source_label"),rs.getObject("chunk_id",UUID.class),rs.getDouble("similarity"),
                rs.getString("context_text"),rs.getString("content_hash"),rs.getBoolean("cited")),id);
    }

    static String hash(String text) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8))); }
        catch (java.security.NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
    private int millis(long nanos) { return (int)Math.min(Integer.MAX_VALUE,nanos/1_000_000); }
    public record SavedSource(String label,UUID chunkId,double similarity,String text,String hash,boolean cited) {}
    public record Stored(UUID id,Scope scope,String question,String model,String status,String answer,String outcome,
                         int inputTokens,int outputTokens,int estimatedInputTokens,boolean usageReported,String error) {}
}
