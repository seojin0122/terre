package kr.terre.renewal.review.dto;

import java.util.List;

/**
 * 근거 상태 바꾸기. ids 를 주면 여러 후보를 한 번에(같은 상태 · 메모). 추가근거필요 · 제외는 메모(이유)가 있어야 한다.
 *
 * @param status UNREVIEWED · KEEP · NEED_MORE · EXCLUDED
 */
public record ReviewRequest(List<Long> ids, String status, String comment) {
}
