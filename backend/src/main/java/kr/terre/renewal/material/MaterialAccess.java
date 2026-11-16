package kr.terre.renewal.material;

import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;

/**
 * 사업장 자료를 누가 볼 수 있는가. 고객사가 올린 보고서라 공통 지역 관측 자료와 규칙이 다르다.
 * - 기업 담당자: 자기 기업 자료만. 등록 · 확인도 여기서만 한다.
 * - 관리자: 사후환경영향조사 · 일반 문서만 읽기(회사 회신: 해당 고객사와 관리자). IBAT · WWF BRF 는 약관 · 이용 범위를 확인하기 전이라 열지 않는다.
 * - 컨설턴트의 프로젝트 문서 조회는 MaterialRepository에서 현재 공유와 담당 관계를 확인한다.
 */
public final class MaterialAccess {

    private MaterialAccess() {
    }

    public static boolean canRead(Actor actor, long orgId, String kind) {
        if (actor.isCorp()) return actor.orgId() != null && actor.orgId() == orgId;
        // 일반 문서도 사후조사처럼 해당 고객사와 관리자만 본다
        return "ADMIN".equals(actor.role()) && (MaterialKinds.POST_EIA.equals(kind) || MaterialKinds.DOCUMENT.equals(kind));
    }

    /** 자료 편집·근거 입력 등 기존 제한 경로에서 사용한다 */
    public static void rejectConsultant(Actor actor) {
        if ("CONSULTANT".equals(actor.role())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "MATERIAL_ROLE_UNDECIDED", "이 사업장 자료 작업은 컨설턴트에게 허용되지 않습니다");
        }
    }

    /** 등록 · 수정 · 확인은 기업 담당자만 한다 */
    public static void requireCorp(Actor actor) {
        if (!actor.isCorp() || actor.orgId() == null) {
            throw new ApiException(HttpStatus.FORBIDDEN, "사업장 자료는 기업 담당자만 등록하고 고칠 수 있습니다");
        }
    }
}
