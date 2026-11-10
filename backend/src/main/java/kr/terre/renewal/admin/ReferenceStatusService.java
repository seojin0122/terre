package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.ReferenceItem;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;

/**
 * 기준 자료 현황(관리자): 무엇이 적용 중인지, 바꾸면 무엇이 달라지고 무엇이 남는지, 코드 수정 없이 바꿀 수 있는지를 한곳에서 본다.
 * 값은 DB 에서 읽고, 바꾸는 방법과 보존 방식은 지금 구현을 그대로 적는다. 구현이 달라지면 함께 고친다.
 */
@Service
public class ReferenceStatusService {

    static final String FILE = "FILE", SETTING = "SETTING", CODE = "CODE";
    static final String ACTIVE = "ACTIVE", EMPTY = "EMPTY", NOT_CONNECTED = "NOT_CONNECTED";
    static final String REFERENCE = "REFERENCE", SPATIAL = "SPATIAL", EXTERNAL = "EXTERNAL";

    private static final String KEPT_IN_DIAGNOSIS = "진단마다 쓴 버전과 결과를 저장합니다. 새 버전을 적용해도 이미 한 진단과 내보낸 보고서는 바뀌지 않습니다.";

    private final ReferenceStatusRepository repo;
    private final kr.terre.renewal.RenewalProperties properties;

    public ReferenceStatusService(ReferenceStatusRepository repo, kr.terre.renewal.RenewalProperties properties) {
        this.repo = repo; this.properties = properties;
    }

    public List<ReferenceItem> list() {
        return List.of(
                table("INDUSTRY_PRESSURE", "업종-압력 대조표", "화면에서 컨설팅팀 대조표를 올려 적용합니다. 예전 버전으로 되돌릴 수 있습니다."),
                table("ISSUE_ACTIVITY", "이슈-활동 대조표", "업종-압력 대조표와 같은 파일로 함께 적용합니다. 예전 버전으로 되돌릴 수 있습니다."),
                frameworks(),
                industryMapping(),
                settings(),
                endangered(),
                protectedAreas(),
                observations(),
                new ReferenceItem("BASEMAP", "배경지도(OpenStreetMap)", EXTERNAL, ACTIVE, "OpenStreetMap", null,
                        repo.sourceAsOf("BASEMAP").orElse(null), null, null, null, CODE,
                        "기능명세에 따라 한 종류만 씁니다. 공급처를 바꾸려면 지도 설정 코드를 고칩니다.",
                        "진단 결과에 쓰지 않는 표시용 자료입니다.", null),
                new ReferenceItem("DOCUMENT_ANALYSIS", "문서 근거 분석(외부 AI 모델)", EXTERNAL, properties.docAnalysisEnabled() ? ACTIVE : NOT_CONNECTED, null, null, null, null, null, null, CODE,
                        "분석 서버와 모델 연결 설정에 따라 사용합니다. 실제 분석 가능 여부는 작업 결과에서 확인합니다.",
                        "분석 결과는 제안으로만 저장하고 사용자가 승인한 내용만 근거가 됩니다.", null),
                new ReferenceItem("IUCN", "IUCN 적색목록 등 유료 외부 자료", EXTERNAL, NOT_CONNECTED, null, null, null, null, null, null, CODE,
                        "공급처마다 수집 · 변환 코드를 추가하고 키는 서버 환경 설정에 둡니다. 이용 조건 확인이 먼저 필요합니다.",
                        "연결하면 공급처 · 버전 · 기준일을 함께 남겨 과거 결과와 구분해야 합니다.", null));
    }

    private ReferenceItem table(String kind, String name, String changeNote) {
        Optional<ReferenceStatusRepository.ActiveVersion> active = repo.activeTable(kind);
        return new ReferenceItem(kind, name, REFERENCE, active.isPresent() ? ACTIVE : EMPTY, "컨설팅팀 대조표",
                active.map(ReferenceStatusRepository.ActiveVersion::label).orElse(null),
                active.map(ReferenceStatusRepository.ActiveVersion::refDate).orElse(null),
                active.map(ReferenceStatusRepository.ActiveVersion::appliedAt).orElse(null),
                active.map(ReferenceStatusRepository.ActiveVersion::registeredAt).orElse(null),
                repo.activeRows(kind), FILE, changeNote, KEPT_IN_DIAGNOSIS, repo.usage(kind));
    }

    private ReferenceItem frameworks() {
        ReferenceStatusRepository.Totals t = repo.frameworks();
        return new ReferenceItem("FRAMEWORK_INDICATOR", "공시 기준 · 지표", REFERENCE, t.rows() > 0 ? ACTIVE : EMPTY, "컨설팅팀 대조표",
                t.version(), repo.activeTable("FRAMEWORK_INDICATOR").map(ReferenceStatusRepository.ActiveVersion::refDate).orElse(null),
                repo.activeTable("FRAMEWORK_INDICATOR").map(ReferenceStatusRepository.ActiveVersion::appliedAt).orElse(null),
                repo.activeTable("FRAMEWORK_INDICATOR").map(ReferenceStatusRepository.ActiveVersion::registeredAt).orElse(null), t.rows(), FILE,
                "지표는 대조표를 올려 갱신하고, 공시 기준의 이름 · 판은 이 화면에서 고칩니다. 새 공시 기준의 지표를 읽어 들이는 규칙은 코드 수정이 필요합니다.",
                "내보낸 보고서는 당시 값을 저장합니다. 보고서 화면은 지금 지표 정의를 보여 줍니다.", null);
    }

    private ReferenceItem industryMapping() {
        Optional<ReferenceStatusRepository.Totals> t = repo.industryMapping();
        return new ReferenceItem("ISIC5_MAPPING", "산업분류 대응표(KSIC-ISIC)", REFERENCE, t.isPresent() ? ACTIVE : EMPTY, "KSIC11-ISIC5 공식 연계 자료",
                t.map(ReferenceStatusRepository.Totals::version).orElse(null), repo.sourceAsOf("ISIC5_MAPPING").orElse(null),
                t.map(ReferenceStatusRepository.Totals::appliedAt).orElse(null), t.map(ReferenceStatusRepository.Totals::registeredAt).orElse(null),
                t.map(ReferenceStatusRepository.Totals::rows).orElse(null), FILE,
                "화면에서 파일을 올려 적용합니다. 압력값과 확인 우선 그룹은 다시 계산하지 않습니다.",
                "진단에 당시 연결 내용을 저장합니다.", null);
    }

    private ReferenceItem settings() {
        return new ReferenceItem("CALC_SETTINGS", "진단 기준값(반경 · 점수 등)", REFERENCE, ACTIVE, "컨설팅팀 규칙 · 개발 잠정값", null, null, null, null,
                repo.settings(), SETTING, "값을 고친 뒤 서버를 다시 시작합니다.", "진단마다 그때의 기준값 전체를 저장합니다.", null);
    }

    private ReferenceItem endangered() {
        ReferenceStatusRepository.Totals t = repo.endangeredList();
        return new ReferenceItem("ENDANGERED_LIST", "공식 보호종 목록", SPATIAL, t.rows() > 0 ? ACTIVE : EMPTY, "국립생태원 멸종위기 야생생물 목록",
                t.version(), repo.sourceAsOf("ENDANGERED").orElse(null), null, null, t.rows(), CODE,
                "화면이 없습니다. 적재 스크립트로 교체합니다. 지금은 목록 한 벌만 보관합니다.",
                "이전 진단의 저장 결과는 유지합니다. 목록을 교체한 뒤 새 진단의 등급을 확인합니다.", null);
    }

    private ReferenceItem protectedAreas() {
        ReferenceStatusRepository.Totals t = repo.protectedAreas();
        return new ReferenceItem("PROTECTED_AREA", "보호지역", SPATIAL, t.rows() > 0 ? ACTIVE : EMPTY, "국토교통부(브이월드) · 국립공원공단",
                t.version(), t.refDate(), null, null, t.rows(), FILE,
                "레이어 설정 화면에서 파일을 올려 추가 · 교체합니다. 기존 레이어를 교체하면 지금 도형을 지우고 다시 넣습니다.",
                "진단마다 보호지역 이름 · 거리 · 겹침을 저장합니다. 도형 자체의 이전 버전은 보관하지 않습니다.", null);
    }

    private ReferenceItem observations() {
        ReferenceStatusRepository.Totals t = repo.observations();
        return new ReferenceItem("SPECIES_OBSERVATION", "종 관측 기록", SPATIAL, t.rows() > 0 ? ACTIVE : EMPTY, "컨설턴트 업로드 CSV",
                null, null, t.appliedAt(), null, t.rows(), FILE,
                "컨설턴트가 고객 프로젝트에서 CSV 를 올립니다. 올린 기록은 모든 고객의 진단과 지도에 함께 쓰입니다.",
                "진단마다 당시 종 목록을 저장합니다.", null);
    }
}
