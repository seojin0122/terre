package kr.terre.domain.report.infrastructure;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import kr.terre.domain.report.infrastructure.entity.ReportSnapshotEntity;
import kr.terre.domain.report.infrastructure.repository.ReportSnapshotJpaRepository;
import kr.terre.domain.report.model.ExportJob;
import kr.terre.domain.report.model.ReportExportStore;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;

/** 스냅샷 본문은 신규 저장만 하고, 이후에는 작업 상태·파일 정보만 조건부로 갱신한다. */
@Repository
@RequiredArgsConstructor
public class ReportExportStoreAdapter implements ReportExportStore {

    private final ReportSnapshotJpaRepository snapshots;
    private final ObjectMapper json;

    @Override
    public ExportJob create(long orgId, long createdBy, ReportFormat format, String framework, Long siteId,
            Map<String, Object> snapshot) {
        var entity = ReportSnapshotEntity.builder()
                .orgId(orgId)
                .createdBy(createdBy)
                .format(format)
                .frameworkCode(framework)
                .siteId(siteId)
                .status(ReportStatus.QUEUED)
                .data(copy(snapshot))
                .build();
        // DB가 정한 created_at과 번호를 읽고, 외부에는 관리 엔티티를 전달하지 않는다.
        return job(snapshots.saveAndFlush(entity));
    }

    @Override
    public Optional<ExportJob> find(long id) {
        return snapshots.findById(id).map(ReportExportStoreAdapter::job);
    }

    @Override
    public List<ExportJob> list(long orgId) {
        return snapshots.findTop20ByOrgIdOrderByIdDesc(orgId).stream()
                .map(ReportExportStoreAdapter::job).toList();
    }

    @Override
    public Map<String, Object> snapshot(long id) {
        var entity = snapshots.findById(id)
                .orElseThrow(() -> new IllegalStateException("보고서 스냅샷을 찾을 수 없습니다: " + id));
        // 호출자가 값을 바꿔도 영속성 문맥을 통해 저장 본문이 갱신되지 않게 한다.
        return copy(entity.getData());
    }

    @Override
    public boolean start(long id) {
        return snapshots.start(id) == 1;
    }

    @Override
    public void complete(long id, String filePath) {
        if (filePath == null || filePath.isBlank()) {
            throw new IllegalArgumentException("만든 보고서 파일 위치가 필요합니다.");
        }
        if (snapshots.complete(id, filePath) != 1) {
            throw new IllegalStateException("실행 중인 보고서만 완료할 수 있습니다: " + id);
        }
    }

    @Override
    public void fail(long id, String message) {
        snapshots.fail(id, message);
    }

    private static ExportJob job(ReportSnapshotEntity entity) {
        return new ExportJob(entity.getId(), entity.getOrgId(), entity.getFormat(), entity.getFrameworkCode(),
                entity.getSiteId(), entity.getStatus(), entity.getMessage(), entity.getCreatedAt(),
                entity.getFinishedAt(), entity.getFilePath());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> copy(Map<String, Object> value) {
        Objects.requireNonNull(value, "보고서 스냅샷이 필요합니다.");
        // BigDecimal 근거의 자릿수를 double로 바꾸지 않고 JSON 구조를 독립 복사한다.
        Map<String, Object> decoded = json.readerFor(Map.class)
                .with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                .readValue(json.writeValueAsString(value));
        return (Map<String, Object>) immutable(decoded);
    }

    private static Object immutable(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new LinkedHashMap<>();
            map.forEach((key, item) -> out.put((String) key, immutable(item)));
            // Map.copyOfはnull値を受け付けないため、スナップショットのnullを保てる形を使う。
            return Collections.unmodifiableMap(out);
        }
        if (value instanceof List<?> list) {
            return list.stream().map(ReportExportStoreAdapter::immutable).toList();
        }
        return value;
    }
}
