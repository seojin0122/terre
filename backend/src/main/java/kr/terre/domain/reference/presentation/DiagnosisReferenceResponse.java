package kr.terre.domain.reference.presentation;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import kr.terre.domain.reference.model.ActiveTableVersion;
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

	/**
	 * 압력 하나(코드·이름·짧은 이름·자연 변화 동인). 계산 결과가 아니라 입력 기준이다. short_name 은 완성본과
	 * 같이 name 을 그대로 쓴다. 완성본과 이름을 맞추기 위해 snake_case 로 나간다.
	 */
	public record PressureItem(String code, String name, @JsonProperty("short_name") String shortName, String driver) {}

	/** 대조표 버전 하나의 지금 활성 메타데이터. 완성본과 이름을 맞추기 위해 세 필드는 snake_case 로 나간다. */
	public record TableVersionItem(long id, String kind, String label,
			@JsonProperty("uploaded_at") Instant uploadedAt,
			@JsonProperty("data_version") String dataVersion,
			@JsonProperty("ref_date") LocalDate refDate) {}

	/** 발전원·압력 목록과 지금 활성인 대조표 버전 전체(종류 무관)를 응답으로 바꾼다. */
	public static DiagnosisReferenceResponse of(List<EnergySource> energySources, List<PressureType> pressures,
			List<ActiveTableVersion> activeTableVersions) {
		return new DiagnosisReferenceResponse(
				energySources.stream().map(e -> new EnergySourceItem(e.code(), e.name())).toList(),
				pressures.stream().map(p -> new PressureItem(p.code(), p.name(), p.name(), p.driver())).toList(),
				activeTableVersions.stream().map(v -> new TableVersionItem(
						v.id(), v.kind(), v.label(), v.uploadedAt(), v.dataVersion(), v.refDate())).toList());
	}
}
