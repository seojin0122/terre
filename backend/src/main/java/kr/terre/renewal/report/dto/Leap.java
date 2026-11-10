package kr.terre.renewal.report.dto;

import java.util.List;

/**
 * TNFD LEAP 요약 표. "TNFD 권고안 기준 요약"이라 다른 공시 기준과 1:1로 대응하지 않는다.
 * 단계마다 TNFD 근거항목(대조표 07의 leap_stage)과 그 준비 상태를 보여 주고, 값은 위치 · 면적처럼 확인되는 것만 채운다.
 *
 * @param basis  표 머리에 붙이는 "TNFD 권고안 기준 요약"
 * @param stages L(위치 파악) · E(의존 · 영향 진단) · A(리스크 · 기회 평가) · P(대응 · 공시 준비)
 */
public record Leap(String basis, List<Stage> stages) {

    /**
     * @param disclosures 이 단계의 TNFD 공시 항목 코드(대조표 순)
     * @param total       이 단계 TNFD 근거항목 수
     * @param fulfilled   그중 충족된 수
     * @param value       확인되는 값(L 단계: 사업장 수 · 면적 합계). 없으면 null
     */
    public record Stage(String code, String name, List<String> disclosures, int total, int fulfilled, String value) {
    }
}
