package kr.terre.renewal.security;

import kr.terre.renewal.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/** 기존 JWT/Redis 인증을 통과한 member를 읽는다. 별도 계정·세션을 만들지 않는다. */
@Component("renewalCurrentUser")
public class CurrentUser {
    private final JdbcTemplate db;
    public CurrentUser(JdbcTemplate db) { this.db = db; }
    public boolean paywall() {
        return Boolean.TRUE.equals(db.queryForObject("SELECT coalesce((SELECT value FROM app_setting WHERE key='plan.paywall_enabled'),'false')='true'", Boolean.class));
    }
    public long userId() {
        var authentication = SecurityContextHolder.getContext().getAuthentication();
        if (!(authentication instanceof JwtAuthenticationToken jwt)) {
            throw new ApiException(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다");
        }
        return Long.parseLong(jwt.getToken().getSubject());
    }
    public Actor actor() {
        return db.query("""
            SELECT m.id,m.role,m.status,m.org_id,o.plan,m.email,m.name,
              coalesce((SELECT value FROM app_setting WHERE key='plan.paywall_enabled'),'false')='true' AS paywall
              FROM member m LEFT JOIN organization o ON o.id=m.org_id WHERE m.id=?
            """, rs -> {
            if (!rs.next()) throw new ApiException(HttpStatus.UNAUTHORIZED, "계정을 찾을 수 없습니다");
            if (!"ACTIVE".equals(rs.getString("status"))) throw new ApiException(HttpStatus.FORBIDDEN, "사용할 수 없는 계정입니다");
            return new Actor(rs.getLong("id"),rs.getString("role"),rs.getObject("org_id",Long.class),
                rs.getString("plan"),rs.getString("email"),rs.getString("name"),rs.getBoolean("paywall"));
        }, userId());
    }
    public Long orgId() {
        Long id = actor().orgId();
        if (id == null) throw new ApiException(HttpStatus.FORBIDDEN, "소속 기업이 없는 계정입니다");
        return id;
    }
}
