/**
 * 첨부 파일 저장소의 포트와 규칙.
 *
 * <p>여러 도메인이 함께 쓰는 저장 경계다(근거 첨부 · 종 후보 문서). 포트({@link
 * kr.terre.global.storage.AttachmentStore})와 저장소 키 · 지문 · 설정만 두고, 실제 저장 방식은
 * {@code infrastructure} 하위 패키지의 어댑터가 맡는다. 도메인을 import 하지 않는다.
 */
package kr.terre.global.storage;
