package kr.terre.domain.reference.presentation;

import java.util.List;
import kr.terre.domain.reference.model.EnergySource;

/**
 * GET /api/v1/reference/diagnosis 의 응답. 진단 입력에 쓰는 기준(발전원 목록 등)을 담는다.
 * frontend/src/lib/api.ts 의 DiagnosisReference 와 이름이 같아야 한다.
 */
public record DiagnosisReferenceResponse(List<EnergySourceItem> energySources) {

	/** 발전원 하나(코드·이름). */
	public record EnergySourceItem(String code, String name) {}

	/** 발전원 목록을 응답으로 바꾼다. */
	public static DiagnosisReferenceResponse of(List<EnergySource> energySources) {
		return new DiagnosisReferenceResponse(
				energySources.stream().map(e -> new EnergySourceItem(e.code(), e.name())).toList());
	}
}
