package kr.terre.domain.evidence.application;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kr.terre.domain.evidence.model.EvidenceReportRepository;
import kr.terre.domain.evidence.model.EvidenceReportRow;
import kr.terre.domain.evidence.model.SavedExplanation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * report 도메인(보고서)이 쓰는 근거 조회 창구. 기업의 한 공시 기준에 속한 근거 전부와, 근거항목별 설명 완료 사유를 공개 값으로 읽어 돌려준다.
 * 현재 입력과 일치하는지(current)를 공개한다. 충족 여부는 report 도메인이 지표의 현재 정의와 출처를 함께 보고 판정한다.
 */
@Service
@RequiredArgsConstructor
public class EvidenceReportQueryService {

	// 근거 · 설명 완료 저장소 포트
	private final EvidenceReportRepository repository;

	/**
	 * 보고서가 읽는 근거 한 줄의 공개 값. model.EvidenceReportRow 대신 이 값만 다른 도메인에 보인다.
	 *
	 * @param current   진단 자동 근거가 지금 사업장 입력과 일치하는지(기업 입력은 항상 true)
	 * @param originKey 만든 곳. report 도메인이 현재 지표의 채우는 방법과 대조한다.
	 */
	public record EvidenceItem(long indicatorId, Long siteId, String sourceKind, String sourceLabel,
			String evidenceClass, String verification, String valueText, BigDecimal valueNum, String unit,
			Long uploadId, String fileName, boolean current, OffsetDateTime updatedAt, String originKey) {
		/** 기존 조회 단위 테스트가 쓰는 생성자. 실제 DB 조회는 원본 출처 키를 명시해 전달한다. */
		public EvidenceItem(long indicatorId, Long siteId, String sourceKind, String sourceLabel,
				String evidenceClass, String verification, String valueText, BigDecimal valueNum, String unit,
				Long uploadId, String fileName, boolean current, boolean qualifies, OffsetDateTime updatedAt) {
			this(indicatorId, siteId, sourceKind, sourceLabel, evidenceClass, verification, valueText, valueNum, unit,
					uploadId, fileName, current, updatedAt,
					"MANUAL".equals(sourceKind) ? "manual" : "assessment");
		}
	}

	/** 저장된 못 채운 이유(설명 완료) 한 줄의 공개 값. kind 는 model.ExplanationKind 대신 이름(name())만 내보낸다. */
	public record Explanation(String kind, String reason, String plan, String estimateValue, String method,
			String assumption, OffsetDateTime updatedAt) {
	}

	/** 그 기업의, 그 공시 기준에 속한 근거 전부. */
	public List<EvidenceItem> evidenceOf(long orgId, String frameworkCode) {
		return repository.findByOrgAndFramework(orgId, frameworkCode).stream().map(EvidenceReportQueryService::toItem)
				.toList();
	}

	/** 근거항목 → (사업장 번호(기업 공통은 0L) → 설명 완료). */
	public Map<Long, Map<Long, Explanation>> explanationsOf(long orgId, String frameworkCode) {
		return repository.explanationsByOrgAndFramework(orgId, frameworkCode).entrySet().stream()
				.collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().entrySet().stream()
						.collect(Collectors.toMap(Map.Entry::getKey,
								bySite -> toExplanation(bySite.getValue())))));
	}

	private static EvidenceItem toItem(EvidenceReportRow row) {
		return new EvidenceItem(row.indicatorId(), row.siteId(), row.sourceKind(), row.sourceLabel(),
				row.evidenceClass(), row.verification(), row.valueText(), row.valueNum(), row.unit(),
				row.uploadId(), row.fileName(), row.isCurrent(), row.updatedAt(), row.originKey());
	}

	private static Explanation toExplanation(SavedExplanation explanation) {
		return new Explanation(explanation.kind().name(), explanation.reason(), explanation.plan(),
				explanation.estimateValue(), explanation.method(), explanation.assumption(),
				explanation.updatedAt());
	}
}
