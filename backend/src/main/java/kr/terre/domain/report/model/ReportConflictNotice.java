package kr.terre.domain.report.model;

import java.util.List;
import java.util.Map;

/** 현재 보고서 화면의 고지를 생성 시점에 고정한다. 회사의 최종 문안 확인과는 구분한다. */
public final class ReportConflictNotice {
    private ReportConflictNotice() { }

    public static Map<String, Object> snapshot() {
        return Map.of("title", "이해상충 고지", "body", List.of(
                "Terre 를 운영하는 땡스카본은 보전 · 복원 활동을 추천하면서, 그 활동을 실행하는 프로젝트도 판매합니다.",
                "추천은 정해진 대조표 기준으로 계산하고, 활동을 맡길 기관은 기업이 자유롭게 고를 수 있습니다."));
    }
}
