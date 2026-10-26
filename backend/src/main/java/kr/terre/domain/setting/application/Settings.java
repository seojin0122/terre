package kr.terre.domain.setting.application;

import kr.terre.domain.setting.model.SettingsRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 조회마다 읽어 표시 설정 변경이 캐시에 가려지지 않게 한다. */
@Service
@RequiredArgsConstructor
public class Settings {
    private final SettingsRepository repository;
    public String get(String key) { return repository.find(key); }
}
