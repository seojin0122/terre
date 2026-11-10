package kr.terre.renewal.report;

import jakarta.validation.Valid;
import kr.terre.renewal.report.dto.CorpInputRequest;
import kr.terre.renewal.report.dto.Coverage;
import kr.terre.renewal.report.dto.ExplanationRequest;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** 근거 채우기: 기업 입력(글 · 숫자 · 첨부 파일), 채우지 못한 이유(설명 완료). 사업장별 근거항목은 ?siteId= 로 사업장을 고른다 */
@RestController("renewalReportEvidenceController")
@RequestMapping("/api/v1/renewal/evidence")
public class EvidenceController {

    private final CurrentUser current;
    private final EvidenceInputService evidence;
    private final kr.terre.domain.report.application.ReportCrosswalkService crosswalk;

    public EvidenceController(CurrentUser current, EvidenceInputService evidence, kr.terre.domain.report.application.ReportCrosswalkService crosswalk) {
        this.current = current;
        this.evidence = evidence;
        this.crosswalk = crosswalk;
    }

    /** 이 근거항목의 기업 입력 근거를 공식 대응표로 이어진 근거항목에 재사용(기능명세 23행) → 근거항목마다 결과 */
    @org.springframework.web.bind.annotation.PostMapping("/indicators/{indicatorId}/reuse")
    public java.util.List<kr.terre.domain.report.application.ReportCrosswalkService.Reuse> reuse(@PathVariable long indicatorId,
                                                                         @RequestBody kr.terre.renewal.report.dto.ReuseRequest req,
                                                                         @RequestParam(required = false) Long orgId) {
        return crosswalk.reuse(current.actor().toNative(), indicatorId, req.targetIds(), orgId);
    }

    /** 기업 입력 근거 저장 → 저장한 뒤의 대응률 */
    @PutMapping("/indicators/{indicatorId}")
    public Coverage corpInput(@PathVariable long indicatorId, @Valid @RequestBody CorpInputRequest req,
                              @RequestParam(required = false) Long orgId, @RequestParam(required = false) Long siteId) {
        return evidence.saveCorpInput(current.actor(), indicatorId, req, orgId, siteId);
    }

    /** 못 채운 근거항목의 사유 저장(설명 완료) → 저장한 뒤의 대응률 */
    @PutMapping("/indicators/{indicatorId}/explanation")
    public Coverage explanation(@PathVariable long indicatorId, @Valid @RequestBody ExplanationRequest req,
                                @RequestParam(required = false) Long orgId, @RequestParam(required = false) Long siteId) {
        return evidence.saveExplanation(current.actor(), indicatorId, req, orgId, siteId);
    }

    /** 사유 지우기 → 지운 뒤의 대응률 */
    @DeleteMapping("/indicators/{indicatorId}/explanation")
    public Coverage deleteExplanation(@PathVariable long indicatorId, @RequestParam(required = false) Long orgId,
                                      @RequestParam(required = false) Long siteId) {
        return evidence.deleteExplanation(current.actor(), indicatorId, orgId, siteId);
    }
}
