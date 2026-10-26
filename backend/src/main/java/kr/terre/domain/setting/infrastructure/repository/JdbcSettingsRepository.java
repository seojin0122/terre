package kr.terre.domain.setting.infrastructure.repository;

import kr.terre.domain.setting.model.SettingsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcSettingsRepository implements SettingsRepository {
    private final JdbcTemplate db;
    @Override public String find(String key) {
        return db.query("SELECT value FROM app_setting WHERE key=?",(rs,n)->rs.getString(1),key).stream().findFirst().orElse(null);
    }
}
