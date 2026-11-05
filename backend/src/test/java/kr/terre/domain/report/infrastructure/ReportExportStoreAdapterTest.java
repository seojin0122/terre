package kr.terre.domain.report.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import kr.terre.domain.report.infrastructure.entity.ReportSnapshotEntity;
import kr.terre.domain.report.infrastructure.repository.ReportSnapshotJpaRepository;
import kr.terre.domain.report.model.ReportFormat;
import kr.terre.domain.report.model.ReportStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.ObjectMapper;

@ExtendWith(MockitoExtension.class)
class ReportExportStoreAdapterTest {

    @Mock
    ReportSnapshotJpaRepository jpa;

    private ReportExportStoreAdapter store;
    private static final OffsetDateTime CREATED = OffsetDateTime.parse("2026-11-03T15:00:00+09:00");

    @BeforeEach
    void setUp() {
        store = new ReportExportStoreAdapter(jpa, new ObjectMapper());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 원본과_분리해_null과_소수_정밀도를_보존하고_DB생성시각을_반환한다() {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("valueNum", new BigDecimal("12345678901234.5678"));
        evidence.put("unit", null);
        List<Object> items = new ArrayList<>(List.of(evidence));
        Map<String, Object> input = new LinkedHashMap<>();
        input.put("items", items);
        input.put("site", null);
        var saved = new ReportSnapshotEntity[1];
        when(jpa.saveAndFlush(any(ReportSnapshotEntity.class))).thenAnswer(call -> {
            saved[0] = call.getArgument(0);
            ReflectionTestUtils.setField(saved[0], "id", 71L);
            ReflectionTestUtils.setField(saved[0], "createdAt", CREATED);
            return saved[0];
        });

        var job = store.create(9, 3, ReportFormat.XLSX, "TNFD", null, input);
        evidence.put("valueNum", BigDecimal.ZERO);
        items.clear();
        input.put("site", "변경 후");

        assertEquals(71L, job.id());
        assertEquals(9L, job.orgId());
        assertEquals(CREATED, job.createdAt());
        assertEquals(ReportStatus.QUEUED, job.status());
        assertNull(job.finishedAt());
        assertNull(job.siteId());
        assertEquals(3L, saved[0].getCreatedBy());
        assertNull(saved[0].getData().get("site"));
        var captured = (Map<String, Object>) ((List<?>) saved[0].getData().get("items")).get(0);
        assertEquals(new BigDecimal("12345678901234.5678"), captured.get("valueNum"));
        assertTrue(captured.containsKey("unit"));
        assertNull(captured.get("unit"));
        assertNotSame(input, saved[0].getData());
    }

    @Test
    @SuppressWarnings("unchecked")
    void 읽은_스냅샷의_중첩값으로_저장된_본문을_바꿀_수_없다() {
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("grade", "I");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("species", new ArrayList<>(List.of(nested)));
        when(jpa.findById(71L)).thenReturn(Optional.of(entity(71, data)));

        Map<String, Object> result = store.snapshot(71);
        assertThrows(UnsupportedOperationException.class, () -> result.put("new", "value"));
        List<Object> species = (List<Object>) result.get("species");
        assertThrows(UnsupportedOperationException.class, species::clear);
        Map<String, Object> speciesValue = (Map<String, Object>) species.get(0);
        assertThrows(UnsupportedOperationException.class, () -> speciesValue.put("grade", "II"));
        nested.put("grade", "II");
        assertEquals("I", speciesValue.get("grade"));
    }

    @Test
    void 작업_메타데이터와_기업별_최신목록을_반환한다() {
        var entity = entity(71, Map.of());
        when(jpa.findById(71L)).thenReturn(Optional.of(entity));
        when(jpa.findById(72L)).thenReturn(Optional.empty());
        when(jpa.findTop20ByOrgIdOrderByIdDesc(9L)).thenReturn(List.of(entity));

        assertEquals(CREATED, store.find(71).orElseThrow().createdAt());
        assertTrue(store.find(72).isEmpty());
        assertEquals(List.of(71L), store.list(9).stream().map(job -> job.id()).toList());
        verify(jpa).findTop20ByOrgIdOrderByIdDesc(9L);
    }

    @Test
    void 원자적_실행권을_얻은_경우에만_start가_true다() {
        when(jpa.start(71L)).thenReturn(1, 0);
        assertTrue(store.start(71));
        assertFalse(store.start(71));
    }

    @Test
    void 완료_조건이_실패하면_성공으로_보고하지_않으며_스냅샷을_다시_저장하지_않는다() {
        when(jpa.complete(71L, "exports/9/71.xlsx")).thenReturn(0);
        assertThrows(IllegalStateException.class, () -> store.complete(71, "exports/9/71.xlsx"));
        verify(jpa).complete(71L, "exports/9/71.xlsx");
        verifyNoMoreInteractions(jpa);
    }

    @Test
    void 파일이_없는_완료는_거절하고_실패상태는_조건부_갱신만_한다() {
        assertThrows(IllegalArgumentException.class, () -> store.complete(71, " "));
        store.fail(71, "파일을 만들지 못했습니다.");
        verify(jpa).fail(71L, "파일을 만들지 못했습니다.");
        verifyNoMoreInteractions(jpa);
    }

    private static ReportSnapshotEntity entity(long id, Map<String, Object> data) {
        var entity = ReportSnapshotEntity.builder().id(id).orgId(9).createdBy(3L)
                .frameworkCode("TNFD").format(ReportFormat.XLSX).data(data).build();
        ReflectionTestUtils.setField(entity, "createdAt", CREATED);
        return entity;
    }
}
