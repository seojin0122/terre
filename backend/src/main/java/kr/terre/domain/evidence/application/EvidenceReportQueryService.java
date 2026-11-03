package kr.terre.domain.evidence.application;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import kr.terre.domain.evidence.model.EvidenceReportRepository;
import kr.terre.domain.evidence.model.EvidenceReportRow;
import kr.terre.domain.evidence.model.ExplanationKind;
import kr.terre.domain.evidence.model.SavedExplanation;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * report 도메인(보고서)이 쓰는 근거 조회 창구. 기업의 한 공시 기준에 속한 근거 전부와, 근거항목별 설명 완료 사유를 공개 값으로 읽어 돌려준다.
 * 충족 판정에 쓸 근거인지(current · qualifies)는 이미 계산해서 내보낸다 — 판정 자체(충족 · 설명 완료 · 미충족)는 report 도메인이 맡는다.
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
	 * @param qualifies 충족 판정에 쓸 근거인지(current 이고 근거 분류가 CORP_INPUT 이 아님)
	 */
	public record EvidenceItem(long indicatorId, Long siteId, String sourceKind, String sourceLabel,
			String evidenceClass, String verification, String valueText, BigDecimal valueNum, String unit,
			Long uploadId, String fileName, boolean current, boolean qualifies, OffsetDateTime updatedAt) {
	}

	/** 저장된 못 채운 이유(설명 완료) 한 줄의 공개 값. */
	public record Explanation(ExplanationKind kind, String reason, String plan, String estimateValue, String method,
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
				row.uploadId(), row.fileName(), row.isCurrent(), row.qualifies(), row.updatedAt());
	}

	private static Explanation toExplanation(SavedExplanation explanation) {
		return new Explanation(explanation.kind(), explanation.reason(), explanation.plan(),
				explanation.estimateValue(), explanation.method(), explanation.assumption(),
				explanation.updatedAt());
	}
}
