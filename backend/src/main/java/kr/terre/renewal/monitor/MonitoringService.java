package kr.terre.renewal.monitor;

import kr.terre.renewal.monitor.MonitoringUploadLog;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.monitor.MonitoringRepository.KpiRow;
import kr.terre.renewal.monitor.MonitoringRepository.ProjectRef;
import kr.terre.renewal.monitor.dto.CsvResult;
import kr.terre.renewal.monitor.dto.KpiRequest;
import kr.terre.renewal.monitor.dto.MonitoringView;
import kr.terre.renewal.monitor.dto.ValueRequest;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 모니터링(기능명세 28 · 29 · 30행, 컨설턴트 · 관리자). 고객 프로젝트마다 활동별 KPI · 기준선 · 목표치를 두고,
 * 연월마다 측정값을 표에서 직접 넣거나 표준 CSV 로 올린다. 기준선 대비 변화율 · 목표 대비 달성률은 {@link KpiRules}.
 * KPI 를 바꾸거나 값이 들어가면 그 KPI 가 채우는 모니터링 근거항목(대조표 07, evidence_rule = monitor)의 근거를 다시 쓴다.
 * KPI · 값을 바꾸는 것은 고객사가 실행 계약 중(ACTIVE)일 때만 된다(32행 '실행 계약 상태(모니터링 접근용)'). 보기는 계약이 끝나도 된다.
 */
@Service("renewalMonitorMonitoringService")
public class MonitoringService {

    static final long MAX_CSV_BYTES = 10L * 1024 * 1024;

    private final MonitoringRepository repo;
    private final MonitoringUploadLog uploads;

    public MonitoringService(MonitoringRepository repo, MonitoringUploadLog uploads) {
        this.repo = repo;
        this.uploads = uploads;
    }

    /** 대시보드 · 중간 보고서: from · to(yyyy-MM) 기간의 측정값, 성과는 기간 안 마지막 측정값 기준 */
    public MonitoringView view(Actor a, long projectId, String from, String to) {
        staffOnly(a);
        ProjectRef p = project(projectId);
        String f = blankMonth(from, "시작 연월");
        String t = blankMonth(to, "끝 연월");
        Map<Long, List<MonitoringView.Value>> values = repo.values(projectId, f, t);
        List<MonitoringView.Kpi> kpis = repo.kpis(projectId).stream().map(k -> {
            List<MonitoringView.Value> vs = values.getOrDefault(k.id(), List.of());
            MonitoringView.Value last = vs.isEmpty() ? null : vs.get(vs.size() - 1);
            return new MonitoringView.Kpi(k.id(), k.name(), k.unit(), k.activityCode(), k.activityName(), k.baseline(), k.baselineMonth(),
                    k.target(), k.targetMonth(), k.indicatorCodes(), k.note(), vs, last,
                    KpiRules.changeRate(k.baseline(), last == null ? null : last.value()),
                    KpiRules.achievement(k.baseline(), k.target(), last == null ? null : last.value()));
        }).toList();
        return new MonitoringView(p.id(), p.orgName(), p.regionName(), p.startMonth(), p.contractStatus(), f, t, kpis,
                repo.monitorIndicators(), repo.activities());
    }

    @Transactional
    public MonitoringView.Kpi create(Actor a, long projectId, KpiRequest r) {
        staffOnly(a);
        ProjectRef p = writable(projectId);
        List<String> codes = check(r, projectId, null);
        long id = repo.insertKpi(projectId, r, codes, a.userId());
        refreshEvidence(p, id);
        return one(a, projectId, id);
    }

    @Transactional
    public MonitoringView.Kpi update(Actor a, long kpiId, KpiRequest r) {
        staffOnly(a);
        KpiRow k = kpi(kpiId);
        ProjectRef p = writable(k.projectId());
        List<String> codes = check(r, k.projectId(), kpiId);
        repo.updateKpi(kpiId, r, codes);
        refreshEvidence(p, kpiId);
        return one(a, k.projectId(), kpiId);
    }

    @Transactional
    public void delete(Actor a, long kpiId) {
        staffOnly(a);
        KpiRow k = kpi(kpiId);
        ProjectRef p = writable(k.projectId());
        repo.deleteEvidence(p.orgId(), kpiId);
        repo.deleteKpi(kpiId);
    }

    /** 한 달 값 직접 넣기 · 고치기 */
    @Transactional
    public MonitoringView.Kpi putValue(Actor a, long kpiId, String month, ValueRequest r) {
        staffOnly(a);
        KpiRow k = kpi(kpiId);
        ProjectRef p = writable(k.projectId());
        if (!KpiRules.month(month)) {
            throw KpiRules.bad("연월을 2026-10 처럼 적어 주세요");
        }
        if (r.value() == null) {
            throw KpiRules.bad("측정값을 적어 주세요");
        }
        if (r.note() != null && r.note().length() > 300) {
            throw KpiRules.bad("메모는 300자까지입니다");
        }
        repo.upsertValue(kpiId, month, r.value(), "DIRECT", r.note(), a.userId());
        refreshEvidence(p, kpiId);
        return one(a, k.projectId(), kpiId);
    }

    @Transactional
    public void deleteValue(Actor a, long kpiId, String month) {
        staffOnly(a);
        KpiRow k = kpi(kpiId);
        ProjectRef p = writable(k.projectId());
        if (repo.deleteValue(kpiId, month) == 0) {
            throw new ApiException(HttpStatus.NOT_FOUND, "그 달 측정값이 없습니다");
        }
        refreshEvidence(p, kpiId);
    }

    /** 표준 CSV(항목 또는 지점, 연월, 측정값). 틀린 행이 있으면 아무것도 저장하지 않는다 */
    @Transactional
    public CsvResult uploadCsv(Actor a, long projectId, MultipartFile file) throws IOException {
        staffOnly(a);
        ProjectRef p = writable(projectId);
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (file.isEmpty() || file.getSize() > MAX_CSV_BYTES || !name.endsWith(".csv")) {
            uploads.record(MonitoringUploadLog.MONITORING_CSV, file.getOriginalFilename(), file.getSize(), a.userId(), projectId, false, null,
                    "10MB 이하 CSV 가 아님");
            throw new ApiException(HttpStatus.BAD_REQUEST, "10MB 이하 CSV 파일(항목, 연월, 측정값)만 올릴 수 있습니다");
        }
        MonitoringCsv.Parsed parsed = MonitoringCsv.parse(file.getBytes(), repo.kpiIdsByName(projectId));
        List<CsvResult.RowError> errors = parsed.errors().stream().map(e -> new CsvResult.RowError(e.rowNo(), e.reason())).toList();
        if (!parsed.ok()) {
            uploads.record(MonitoringUploadLog.MONITORING_CSV, file.getOriginalFilename(), file.getSize(), a.userId(), projectId, false, null,
                    "형식 오류 " + parsed.errorCount() + "행 (첫 오류: " + errors.get(0).row() + "행 " + errors.get(0).reason() + ")");
            return new CsvResult(false, 0, 0, errors, parsed.errorCount());
        }
        for (MonitoringCsv.Row r : parsed.rows()) {
            repo.upsertValue(r.kpiId(), r.month(), r.value(), "CSV", null, a.userId());
        }
        Set<Long> touched = parsed.rows().stream().map(MonitoringCsv.Row::kpiId).collect(Collectors.toSet());
        touched.forEach(id -> refreshEvidence(p, id));
        uploads.record(MonitoringUploadLog.MONITORING_CSV, file.getOriginalFilename(), file.getSize(), a.userId(), projectId, true, parsed.rows().size(),
                "KPI " + touched.size() + "개에 측정값 " + parsed.rows().size() + "행");
        return new CsvResult(true, parsed.rows().size(), touched.size(), List.of(), 0);
    }

    /**
     * 이 KPI 가 채우는 근거항목의 근거를 다시 쓴다. 측정값이 하나라도 있어야 근거가 되고(기준선만으로는 근거가 아님),
     * 문장은 최근 측정값 · 기준선 대비 변화율 · 목표 대비 달성률이다. 신뢰도는 Potential(검토 · 승인 전)이다
     */
    void refreshEvidence(ProjectRef p, long kpiId) {
        KpiRow k = kpi(kpiId);
        MonitoringView.Value last = repo.latest(kpiId).orElse(null);
        String text = last == null ? null : String.format("%s: %s %s (%s 측정) · 기준선 %s %s (%s) 대비 변화율 %s · 목표 %s %s 대비 달성률 %s",
                k.name(), KpiRules.num(last.value()), k.unit(), last.month(), KpiRules.num(k.baseline()), k.unit(), k.baselineMonth(),
                KpiRules.pct(KpiRules.changeRate(k.baseline(), last.value())), KpiRules.num(k.target()), k.unit(),
                KpiRules.pct(KpiRules.achievement(k.baseline(), k.target(), last.value())));
        repo.replaceEvidence(p.orgId(), kpiId, k.indicatorCodes(), text,
                "모니터링 · " + p.regionName() + (k.activityName() == null ? "" : " · " + k.activityName()));
    }

    /** 입력 확인. 근거항목은 지금 대조표의 모니터링 근거항목 중에서만 고른다(돌려줄 때는 겹친 것 없이) */
    private List<String> check(KpiRequest r, long projectId, Long exceptId) {
        KpiRules.validate(r);
        if (repo.nameTaken(projectId, r.name(), exceptId)) {
            throw KpiRules.bad("이 프로젝트에 같은 이름의 KPI 가 있습니다");
        }
        if (r.activityCode() != null && !r.activityCode().isBlank() && !repo.activityExists(r.activityCode())) {
            throw KpiRules.bad("없는 활동입니다");
        }
        List<String> codes = r.indicatorCodes() == null ? List.of() : r.indicatorCodes().stream().distinct().toList();
        Set<String> allowed = repo.monitorIndicators().stream().map(MonitoringView.IndicatorOption::code).collect(Collectors.toSet());
        List<String> unknown = codes.stream().filter(c -> !allowed.contains(c)).toList();
        if (!unknown.isEmpty()) {
            throw KpiRules.bad("모니터링으로 채우는 근거항목이 아닙니다: " + String.join(", ", unknown));
        }
        return codes;
    }

    private MonitoringView.Kpi one(Actor a, long projectId, long kpiId) {
        return view(a, projectId, null, null).kpis().stream().filter(x -> x.id() == kpiId).findFirst().orElseThrow();
    }

    private ProjectRef project(long id) {
        return repo.project(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "없는 프로젝트입니다"));
    }

    private KpiRow kpi(long id) {
        return repo.kpi(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "없는 KPI 입니다"));
    }

    /** 바꾸기는 실행 계약 중인 고객사만 */
    private ProjectRef writable(long projectId) {
        ProjectRef p = project(projectId);
        if (!"ACTIVE".equals(p.contractStatus())) {
            throw new ApiException(HttpStatus.CONFLICT, "실행 계약 중인 고객사가 아니라서 모니터링 값을 바꿀 수 없습니다(보기만 됩니다)");
        }
        return p;
    }

    private static String blankMonth(String m, String what) {
        if (m == null || m.isBlank()) {
            return null;
        }
        if (!KpiRules.month(m)) {
            throw KpiRules.bad(what + "을 2026-10 처럼 적어 주세요");
        }
        return m;
    }

    private static void staffOnly(Actor a) {
        if (!a.isStaff()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "컨설턴트만 쓸 수 있습니다");
        }
    }
}
