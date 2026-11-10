package kr.terre.renewal.monitor;

import kr.terre.renewal.monitor.dto.CsvResult;
import kr.terre.renewal.monitor.dto.KpiRequest;
import kr.terre.renewal.monitor.dto.MonitoringView;
import kr.terre.renewal.monitor.dto.ValueRequest;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;

/** 모니터링: 고객 프로젝트의 KPI · 월별 측정값 · 표준 CSV (컨설턴트 · 관리자) */
@RestController("renewalMonitorMonitoringController")
public class MonitoringController {

    private final CurrentUser current;
    private final MonitoringService monitoring;

    public MonitoringController(CurrentUser current, MonitoringService monitoring) {
        this.current = current;
        this.monitoring = monitoring;
    }

    /** 대시보드 · 중간 보고서 값. from · to 는 yyyy-MM(없으면 전체) */
    @GetMapping("/api/v1/renewal/projects/{id}/monitoring")
    public MonitoringView view(@PathVariable long id, @RequestParam(required = false) String from, @RequestParam(required = false) String to) {
        return monitoring.view(current.actor(), id, from, to);
    }

    @PostMapping("/api/v1/renewal/projects/{id}/kpis")
    public ResponseEntity<MonitoringView.Kpi> create(@PathVariable long id, @RequestBody KpiRequest req) {
        return ResponseEntity.status(HttpStatus.CREATED).body(monitoring.create(current.actor(), id, req));
    }

    @PutMapping("/api/v1/renewal/kpis/{id}")
    public MonitoringView.Kpi update(@PathVariable long id, @RequestBody KpiRequest req) {
        return monitoring.update(current.actor(), id, req);
    }

    @DeleteMapping("/api/v1/renewal/kpis/{id}")
    public ResponseEntity<Void> delete(@PathVariable long id) {
        monitoring.delete(current.actor(), id);
        return ResponseEntity.noContent().build();
    }

    @PutMapping("/api/v1/renewal/kpis/{id}/values/{month}")
    public MonitoringView.Kpi putValue(@PathVariable long id, @PathVariable String month, @RequestBody ValueRequest req) {
        return monitoring.putValue(current.actor(), id, month, req);
    }

    @DeleteMapping("/api/v1/renewal/kpis/{id}/values/{month}")
    public ResponseEntity<Void> deleteValue(@PathVariable long id, @PathVariable String month) {
        monitoring.deleteValue(current.actor(), id, month);
        return ResponseEntity.noContent().build();
    }

    /** 표준 CSV 올리기. 틀린 행이 있으면 400 + 행 번호 · 이유, 저장 안 함 */
    @PostMapping(value = "/api/v1/renewal/projects/{id}/monitoring/csv", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<CsvResult> csv(@PathVariable long id, @RequestParam("file") MultipartFile file) throws IOException {
        CsvResult r = monitoring.uploadCsv(current.actor(), id, file);
        return ResponseEntity.status(r.saved() ? HttpStatus.CREATED : HttpStatus.BAD_REQUEST).body(r);
    }
}
