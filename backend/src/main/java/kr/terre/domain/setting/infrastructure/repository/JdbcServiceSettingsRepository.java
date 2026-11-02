package kr.terre.domain.setting.infrastructure.repository;

import java.util.Map;
import kr.terre.domain.setting.model.ServiceSettingsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcServiceSettingsRepository implements ServiceSettingsRepository {
    private final JdbcTemplate db;
    @Override public void upsertAll(Map<String,String> values) {
        var rows = values.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(e -> new Object[]{e.getKey(),e.getValue()}).toList();
        db.batchUpdate("INSERT INTO app_setting(key,value) VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value=EXCLUDED.value",rows);
    }
}
