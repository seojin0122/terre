/**
 * 첨부 파일 저장소 포트의 구현(어댑터).
 *
 * <p>서버 디스크({@code LocalAttachmentStore})와 S3 호환 오브젝트 스토리지
 * ({@code S3AttachmentStore})를 {@code terre.storage.kind} 로 고른다. 둘 중 하나만 빈으로 올라간다.
 *
 * <p>경로 · 파일 이름 · 외부 API 의 사정은 여기서 끝내고 바깥에는 저장소 키와 사본만 넘긴다.
 */
package kr.terre.global.storage.infrastructure;
