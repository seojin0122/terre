package kr.terre.domain.species.application;

import java.util.List;
import kr.terre.domain.setting.application.Settings;
import kr.terre.domain.species.model.RegionSpecies;
import kr.terre.domain.species.model.RegionSpecies.PhotoStatus;
import kr.terre.domain.species.model.RegionSpecies.Status;
import kr.terre.domain.species.model.RegionSpeciesRepository;
import kr.terre.domain.species.model.SpeciesCardPolicy;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class RegionSpeciesService {
    private final RegionSpeciesRepository repository;
    private final Settings settings;
    private final SpeciesDisplaySettings displaySettings;

    public RegionSpeciesView get(Actor actor, List<String> codes) {
        return RegionSpeciesView.from(query(actor, codes));
    }

    private RegionSpecies query(Actor actor, List<String> codes) {
        if (actor == null || actor.role() == null) throw new CustomException(ErrorCode.FORBIDDEN);
        if (codes == null || codes.isEmpty() || codes.size() > 20
                || codes.stream().anyMatch(code -> code == null || !code.matches("[0-9]{2,20}"))) {
            throw new CustomException(ErrorCode.INVALID_REQUEST);
        }
        // 지역별 종 집계는 모든 고객이 함께 쓰지만, 소속 검증과 원본 프로젝트 권한은 유지한다.
        switch (actor.role()) {
            case CORP -> {
                if (actor.orgId() == null || actor.orgId() <= 0) throw new CustomException(ErrorCode.FORBIDDEN);
            }
            case CONSULTANT, ADMIN -> { }
        }
        String legacyFields = settings.get("species.card_fields." + actor.role().name());
        // 이슈 그룹별 무료 범위는 결과 열람 정책이며 종 목록 전체 숨김과 연결하지 않는다.
        SpeciesCardPolicy policy = SpeciesCardPolicy.read(legacyFields,null);
        var selection = displaySettings.selection(actor.role().name());
        var settingsStatus = selection.valid() ? policy.status() : SpeciesCardPolicy.Status.INVALID;
        if (settingsStatus != SpeciesCardPolicy.Status.INVALID && settings.get(SpeciesDisplaySettings.key(actor.role().name())) != null)
            settingsStatus = SpeciesCardPolicy.Status.CONFIGURED;
        var data = repository.find(codes);
        Status status = !data.datasetPresent() ? Status.NO_DATA
                : !data.matchingRecords() ? Status.NO_RECORDS : Status.AVAILABLE;
        boolean available = status == Status.AVAILABLE;
        String note = available ? "등록된 관측 기록 기준입니다. 서식 부재나 안전함을 뜻하지 않습니다."
                : "이 지역에서 확인할 수 있는 관측 자료가 없습니다. 조사 여부와 서식 부재를 판단할 수 없습니다.";
        boolean includeDisplayFields = legacyFields == null || settings.get(SpeciesDisplaySettings.key(actor.role().name())) != null;
        var cards = data.cards().stream().map(card -> selection.project(card,policy.display(card),includeDisplayFields))
                .filter(card -> !card.fields().isEmpty()).toList();
        PhotoStatus photos = !policy.photosVisible() || !selection.valid() ? PhotoStatus.HIDDEN
                : cards.stream().anyMatch(card -> card.fields().get("photoUrl") != null) ? PhotoStatus.AVAILABLE : PhotoStatus.NO_DATA;
        var summary = new RegionSpecies.Summary(available ? data.total() : null, available ? data.grade1() : null,
                available ? data.grade2() : null, data.lastYear(), data.source(), note, status);
        return new RegionSpecies(summary, cards, photos, settingsStatus);
    }
}
