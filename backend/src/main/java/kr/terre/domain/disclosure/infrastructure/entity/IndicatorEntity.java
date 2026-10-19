package kr.terre.domain.disclosure.infrastructure.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 공시 지표 (대조표 07) 표(indicator)와 짝인 JPA 엔티티. 표 정의의 원본은 Flyway 마이그레이션이에요. */
@Entity
@Table(name = "indicator")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class IndicatorEntity {

	/** 번호 */
	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	@Column(name = "id")
	private Long id;

	/** 공시 기준 코드 — → 공시 기준(framework) */
	@Column(name = "framework_code", length = 20, nullable = false)
	private String frameworkCode;

	/** 지표 코드 */
	@Column(name = "code", length = 40, nullable = false)
	private String code;

	/** 이름 */
	@Column(name = "name", length = 200, nullable = false)
	private String name;

	/** 영역 — 예: 전략, 거버넌스 */
	@Column(name = "pillar", length = 60)
	private String pillar;

	/** 채우는 방법 — map 지도 · diag 진단 · cand 분석 초안 · corp 기업 입력 */
	@Column(name = "evidence_rule", length = 20, nullable = false)
	@Builder.Default
	private String evidenceRule = "corp";

	/** 필요한 자료 */
	@Column(name = "required_data")
	private String requiredData;

	/** 정렬 순서 */
	@Column(name = "sort", nullable = false)
	private int sort;

	/** 출처 */
	@Column(name = "source", length = 200)
	private String source;

	/** 초안 문구 */
	@Column(name = "draft_template")
	private String draftTemplate;

	/** 사용 여부 */
	@Column(name = "active", nullable = false)
	@Builder.Default
	private boolean active = true;

	/** 공시 항목 코드 */
	@Column(name = "disclosure_code", length = 40)
	private String disclosureCode;

	/** 공시 항목 이름 */
	@Column(name = "disclosure_name", length = 200)
	private String disclosureName;

	/** 공시 항목 원문 이름 */
	@Column(name = "disclosure_name_orig", length = 300)
	private String disclosureNameOrig;

	/** 요약 */
	@Column(name = "summary")
	private String summary;

	/** LEAP 단계 — TNFD L · E · A · P */
	@Column(name = "leap_stage", length = 10)
	private String leapStage;

	/** 근거 분류 — SECURED 확보 완료 · OBTAINABLE 확보 가능 · CORP_INPUT 기업 입력 */
	@Column(name = "evidence_class", length = 20)
	private String evidenceClass;

	/** 근거 받는 경로 */
	@Column(name = "supply_channel", length = 200)
	private String supplyChannel;

	/** 입력 방식 — text · number · file · csv · map · auto */
	@Column(name = "input_type", length = 20)
	private String inputType;

	/** 구현 범위 — MVP · 추가 구현 */
	@Column(name = "mvp_scope", length = 40)
	private String mvpScope;

	/** TNFD 대응 항목 */
	@Column(name = "crosswalk_tnfd", length = 500)
	private String crosswalkTnfd;

	/** ESRS 대응 항목 */
	@Column(name = "crosswalk_esrs", length = 500)
	private String crosswalkEsrs;

	/** 파일 분석용 짧은 코드 */
	@Column(name = "screen_code", length = 40)
	private String screenCode;

	/** 데이터 버전 */
	@Column(name = "data_version", length = 40)
	private String dataVersion;

	/** 기준일 */
	@Column(name = "ref_date")
	private LocalDate refDate;

	/** 사업장별로 받기 — 참이면 사업장마다 따로 채워요 */
	@Column(name = "site_scoped", nullable = false)
	private boolean siteScoped;
}
