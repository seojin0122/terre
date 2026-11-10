package kr.terre.renewal.report.dto;

import java.util.List;

/**
 * 프레임워크 간 지표 대응표 한 줄(기능명세 23행). 대응은 대조표 07 의 공식 대응표 칸(crosswalk_tnfd · crosswalk_esrs)을 그대로 쓴다.
 *
 * @param crosswalk  대조표에 적힌 대응 글(그대로)
 * @param links      그 글에서 이 서비스의 근거항목으로 이어지는 것(공시 번호가 같은 근거항목). 반대 방향 대응도 함께 넣는다
 * @param unresolved 대응 글 중 이 서비스에 근거항목이 없는 부분(예: ESRS 2 GOV-1, TNFD A3.0)
 * @param hasInput   기업이 이 근거항목에 직접 넣은 근거(글 · 파일)가 있는지. 있으면 이어진 기업 입력 근거항목에 재사용할 수 있다
 */
public record CrosswalkRow(long indicatorId, String framework, String code, String name, String disclosureCode, String rule,
                           String inputType, boolean siteScoped, String status, String crosswalk, List<Link> links,
                           List<String> unresolved, boolean hasInput) {

    public record Link(long indicatorId, String framework, String code, String name, String disclosureCode, String rule,
                       String inputType, boolean siteScoped, String status) {
    }

    /** 재사용 결과 하나. ok 가 false 면 message 가 이유 */
    public record Reuse(long indicatorId, String code, boolean ok, String message) {
    }
}
