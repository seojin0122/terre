package kr.terre.domain.setting.model;

import java.util.Map;

public interface ServiceSettingsRepository {
    void upsertAll(Map<String,String> values);
}
