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
        RegionSpecies.Scope scope = switch (actor.role()) {
            case ADMIN -> new RegionSpecies.Scope(true, null, null);
            case CORP -> {
                if (actor.orgId() == null || actor.orgId() <= 0) throw new CustomException(ErrorCode.FORBIDDEN);
                yield new RegionSpecies.Scope(false, actor.orgId(), null);
            }
            // shortcut: 담당자 연결표가 없어 생성자만 허용하며, 103번 배정 기능 연결 시 범위를 확장한다.
            case CONSULTANT -> new RegionSpecies.Scope(false, null, actor.memberId());
        };
        String legacyFields = settings.get("species.card_fields." + actor.role().name());
        SpeciesCardPolicy policy = SpeciesCardPolicy.read(legacyFields,
                settings.get("species.free_access"));
        var selection = displaySettings.selection(actor.role().name());
        var settingsStatus = selection.valid() ? policy.status() : SpeciesCardPolicy.Status.INVALID;
        if (settingsStatus != SpeciesCardPolicy.Status.INVALID && settings.get(SpeciesDisplaySettings.key(actor.role().name())) != null)
            settingsStatus = SpeciesCardPolicy.Status.CONFIGURED;
        if (scope.orgId() != null && !policy.freeAccess() && repository.isFreeOrganization(scope.orgId())) {
            var summary = new RegionSpecies.Summary(null, null, null, null, null,
                    "현재 무료 열람 범위에서 잠긴 자료입니다.", Status.LOCKED);
            return new RegionSpecies(summary, List.of(), PhotoStatus.HIDDEN, settingsStatus);
        }

        var data = repository.find(codes, scope);
        Status status = !data.datasetPresent() ? Status.NO_DATA
                : !data.matchingRecords() ? Status.NO_RECORDS : Status.AVAILABLE;
        boolean available = status == Status.AVAILABLE;
        String note = available ? "접근 가능한 프로젝트의 관측 기록 기준입니다. 서식 부재나 안전함을 뜻하지 않습니다."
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
