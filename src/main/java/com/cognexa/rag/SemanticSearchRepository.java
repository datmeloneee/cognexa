package com.cognexa.rag;

import com.cognexa.embedding.EmbeddingProperties;
import com.cognexa.rag.RagTypes.*;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import java.util.*;

@Repository
public class SemanticSearchRepository {
    private final NamedParameterJdbcTemplate jdbc;
    private final EmbeddingProperties embedding;
    private final RagProperties properties;
    public SemanticSearchRepository(NamedParameterJdbcTemplate jdbc,EmbeddingProperties embedding,RagProperties properties) {
        this.jdbc=jdbc; this.embedding=embedding; this.properties=properties;
    }

    public List<Evidence> search(UUID user,Scope scope,float[] vector) {
        if (vector.length!=1024) throw new RagFailure("INVALID_QUERY_VECTOR");
        var literal=new StringJoiner(",","[","]");
        double norm=0;
        for (float value:vector) {
            if (!Float.isFinite(value)) throw new RagFailure("INVALID_QUERY_VECTOR");
            norm+=(double)value*value; literal.add(Float.toString(value));
        }
        if (norm==0) throw new RagFailure("INVALID_QUERY_VECTOR");
        var args=arguments(user,scope);
        args.put("vector",literal.toString()); args.put("limit",properties.candidateK());
        args.put("minimum",properties.minSimilarity());
        // Must run in a short transaction: these settings never leak to pooled connections.
        jdbc.getJdbcTemplate().execute("SET LOCAL hnsw.iterative_scan = 'strict_order'");
        jdbc.getJdbcTemplate().execute("SET LOCAL hnsw.ef_search = 100");
        String sql=cte(scope)+"SELECT c.id,1-(c.embedding <=> CAST(:vector AS vector)) AS similarity "
                + fromAndWhere(scope)+" AND 1-(c.embedding <=> CAST(:vector AS vector)) >= :minimum "
                +" ORDER BY c.embedding <=> CAST(:vector AS vector) LIMIT :limit";
        Map<UUID,Double> hits=new LinkedHashMap<>();
        jdbc.query(sql,args,(rs)->{ hits.put(rs.getObject(1,UUID.class),rs.getDouble(2)); });
        return hydrate(user,scope,hits);
    }

    public List<Evidence> hydrate(UUID user,Scope scope,Map<UUID,Double> hits) {
        if (hits.isEmpty()) return List.of();
        var args=arguments(user,scope); args.put("ids",hits.keySet());
        return jdbc.query(cte(scope)+"""
                SELECT c.id,c.channel_id,c.message_id,c.document_id,c.chunk_index,c.content,
                    COALESCE(d.filename,'Сообщение') AS title,COALESCE(m.created_at,d.created_at) AS published_at
                """+fromAndWhere(scope)+" AND c.id IN (:ids)",args,(rs,n)->new Evidence(
                        rs.getObject(1,UUID.class),rs.getObject(2,UUID.class),rs.getObject(3,UUID.class),rs.getObject(4,UUID.class),
                        rs.getInt(5),rs.getString(6),rs.getString(7),rs.getTimestamp(8).toInstant(),hits.get(rs.getObject(1,UUID.class))));
    }

    private Map<String,Object> arguments(UUID user,Scope scope) {
        Map<String,Object> args=new HashMap<>(); args.put("user",user); args.put("scope",scope.id()); args.put("model",embedding.model());
        return args;
    }

    private String cte(Scope scope) {
        return scope.type()==ScopeType.THREAD ? """
                WITH RECURSIVE thread AS (
                    SELECT id FROM messages WHERE id=:scope
                    UNION SELECT m.id FROM messages m JOIN thread t ON m.reply_to_id=t.id
                )
                """ : "";
    }

    private String fromAndWhere(Scope scope) {
        String filter=switch(scope.type()) {
            case CHANNEL -> "ch.id=:scope";
            case COMMUNITY -> "ch.community_id=:scope";
            case THREAD -> "c.message_id IN (SELECT id FROM thread)";
        };
        return """
                FROM chunks c JOIN channels ch ON ch.id=c.channel_id JOIN communities co ON co.id=ch.community_id
                LEFT JOIN messages m ON m.id=c.message_id AND m.channel_id=c.channel_id
                LEFT JOIN documents d ON d.id=c.document_id AND d.channel_id=c.channel_id
                WHERE c.embedding_model=:model
                  AND EXISTS (SELECT 1 FROM users u WHERE u.id=:user AND u.is_active)
                  AND (co.visibility='PUBLIC' OR EXISTS
                       (SELECT 1 FROM community_members cm WHERE cm.community_id=co.id AND cm.user_id=:user))
                  AND ((m.id IS NOT NULL AND m.deleted_at IS NULL AND m.updated_at<=c.created_at)
                       OR (d.id IS NOT NULL AND d.status='READY'))
                  AND
                """+filter;
    }
}
