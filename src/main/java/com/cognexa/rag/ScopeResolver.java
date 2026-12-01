package com.cognexa.rag;

import com.cognexa.access.AccessService;
import com.cognexa.rag.RagTypes.*;
import com.cognexa.shared.web.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import java.util.UUID;

@Component
public class ScopeResolver {
    private final JdbcTemplate jdbc;
    private final AccessService access;
    public ScopeResolver(JdbcTemplate jdbc,AccessService access) { this.jdbc=jdbc; this.access=access; }
    public Scope resolve(UUID user,ScopeType type,UUID id) {
        String sql=switch(type) {
            case COMMUNITY -> "SELECT id AS community_id,NULL::uuid AS channel_id FROM communities WHERE id=?";
            case CHANNEL -> "SELECT community_id,id AS channel_id FROM channels WHERE id=?";
            case THREAD -> "SELECT c.community_id,c.id AS channel_id FROM messages m JOIN channels c ON c.id=m.channel_id WHERE m.id=? AND m.deleted_at IS NULL";
        };
        var rows=jdbc.query(sql,(rs,n)->new Scope(type,id,rs.getObject(1,UUID.class),rs.getObject(2,UUID.class)),id);
        if (rows.isEmpty()) throw ApiException.notFound();
        Scope scope=rows.getFirst();
        access.requireCanRead(user,scope.communityId());
        if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM users WHERE id=? AND is_active)",Boolean.class,user)))
            throw ApiException.unauthorized();
        return scope;
    }
}
