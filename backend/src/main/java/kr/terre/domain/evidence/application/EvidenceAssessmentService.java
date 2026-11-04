package kr.terre.domain.evidence.application;

import java.math.BigDecimal;
import java.util.List;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.AssessmentEvidenceText;
import kr.terre.domain.evidence.model.EvidenceAssessmentRepository;
import kr.terre.domain.evidence.model.GeneratedAssessmentEvidence;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 진단을 저장할 때 지도(map)·진단(diag)·사업장(site) 지표의 실제 자동 근거를 남기는 유스케이스.
 * 같은 진단에서 계산한 사실을 받아 결과 행 저장 전에도 안전하게 문장을 만들고, 재진단 때 내용과 출처를 갱신한다.
 */
@Service
@RequiredArgsConstructor
public class EvidenceAssessmentService {

	// 지금 쓰는 지표를 채우는 방법(evidence_rule)별로 읽는 공시 도메인 공개 서비스
	private final IndicatorInputService indicatorInputService;
	// 진단 자동 근거 저장소 포트
	private final EvidenceAssessmentRepository repository;

	/** assessment 도메인이 방금 계산한 값만 넘기는 공개 계약. DB 결과 행을 아직 저장하지 않았어도 사용할 수 있다. */
	public record AssessmentFacts(String siteName, String industryName, String locationLevel,
			Double nearestSensitiveAreaM, boolean protectedLayerAvailable, boolean speciesPresent,
			BigDecimal areaHa, String regionCode, double lat, double lng, int coreRadiusM,
			List<String> pressures, List<String> firstIssues, List<String> checkIssues, String tableLabel) {
	}

	/** 지도·진단·사업장 지표에 가용한 자동 근거를 쓰고, 더는 가용하지 않으면 해당 자동 행만 지운다. */
	@Transactional
	public void recordFromAssessment(long orgId, long siteId, long assessmentId, AssessmentFacts facts) {
		AssessmentEvidenceText.Facts textFacts = new AssessmentEvidenceText.Facts(facts.siteName(),
				facts.industryName(), facts.locationLevel(), facts.nearestSensitiveAreaM(),
				facts.protectedLayerAvailable(), facts.speciesPresent(), facts.areaHa(), facts.regionCode(),
				facts.lat(), facts.lng(), facts.coreRadiusM(), facts.pressures(), facts.firstIssues(),
				facts.checkIssues(), facts.tableLabel());
		for (String rule : List.of("map", "diag", "site")) {
			for (var indicator : indicatorInputService.listActiveByRule(rule)) {
				GeneratedAssessmentEvidence generated = AssessmentEvidenceText.generate(indicator.id(),
						indicator.code(), indicator.name(), rule, indicator.mvpScope(), textFacts);
				if (generated == null) {
					// 생성할 자료가 사라진 자동 행만 제거한다. 기업 입력(manual)은 보존한다.
					repository.deleteAssessmentEvidence(orgId, siteId, indicator.id());
				} else {
					repository.upsertAssessmentEvidence(orgId, siteId, assessmentId, generated);
				}
			}
		}
	}
}
