package kr.terre.domain.reference.presentation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.reference.model.CompanyTableVersion;
import kr.terre.domain.reference.model.EnergySource;
import kr.terre.domain.reference.model.PressureType;

/**
 * GET /api/v1/reference/diagnosis 의 응답. 진단 입력에 쓰는 기준(압력·발전원·대조표 버전)을 담는다.
 * frontend/src/lib/api.ts 의 DiagnosisReference 와 이름이 같아야 한다.
 */
public record DiagnosisReferenceResponse(
		List<EnergySourceItem> energySources, List<PressureItem> pressures, List<TableVersionItem> tableVersions) {

	/** 발전원 하나(코드·이름). */
	public record EnergySourceItem(String code, String name) {}

	/** 압력 하나(코드·이름·자연 변화 동인). 계산 결과가 아니라 입력 기준이다. */
	public record PressureItem(String code, String name, String driver) {}

	/** 대조표 버전 하나의 지금 활성 메타데이터. */
	public record TableVersionItem(long id, String kind, String label, Instant uploadedAt, String dataVersion, LocalDate refDate) {}

	/** 발전원·압력 목록과 활성 대조표 버전을 응답으로 바꾼다. 활성 버전이 없으면 tableVersions 는 빈 목록이다. */
	public static DiagnosisReferenceResponse of(List<EnergySource> energySources, List<PressureType> pressures,
			String tableVersionKind, CompanyTableVersion activeTableVersion) {
		return new DiagnosisReferenceResponse(
				energySources.stream().map(e -> new EnergySourceItem(e.code(), e.name())).toList(),
				pressures.stream().map(p -> new PressureItem(p.code(), p.name(), p.driver())).toList(),
				activeTableVersion == null ? List.of() : List.of(new TableVersionItem(activeTableVersion.id(),
						tableVersionKind, activeTableVersion.label(), activeTableVersion.uploadedAt(),
						activeTableVersion.dataVersion(), activeTableVersion.refDate())));
	}
}
