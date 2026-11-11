package kr.terre.global.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;

/** API 오류 응답의 HTTP 상태·code·기본 메시지를 한곳에서 정한다. */
@Getter
@RequiredArgsConstructor
public enum ErrorCode {

	INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),
	INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "이메일 또는 비밀번호가 맞지 않습니다."),
	ACCOUNT_DISABLED(HttpStatus.FORBIDDEN, "정지된 계정입니다."),
	INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "다시 로그인해 주세요."),
	MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다."),
	MAP_TILE_NOT_FOUND(HttpStatus.NOT_FOUND, "없는 타일입니다."),
	REGION_NOT_FOUND(HttpStatus.NOT_FOUND, "지역을 찾을 수 없습니다."),
	CUSTOMER_NOT_ACTIVE(HttpStatus.BAD_REQUEST, "존재하는 실행 계약 고객사를 골라 주세요."),
	PROJECT_NOT_FOUND(HttpStatus.NOT_FOUND, "프로젝트를 찾을 수 없습니다."),
	CANDIDATE_NOT_FOUND(HttpStatus.NOT_FOUND, "후보를 찾을 수 없습니다."),
	CANDIDATE_FILE_NOT_FOUND(HttpStatus.NOT_FOUND, "후보의 원본 문서를 찾을 수 없습니다."),
	CANDIDATE_DOCUMENT_INVALID(HttpStatus.UNPROCESSABLE_CONTENT, "문서를 읽을 수 없습니다. 파일 손상이나 암호 설정을 확인해 주세요."),
	CANDIDATE_DOCUMENT_LIMIT(HttpStatus.PAYLOAD_TOO_LARGE, "문서에서 처리할 수 있는 분량을 넘었습니다."),
	ASSESSMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "진단을 찾을 수 없습니다."),
	SPECIES_EVIDENCE_CONFLICT(HttpStatus.CONFLICT, "같은 트랜잭션에서 만든 미고정 진단에 신뢰도를 한 번만 저장할 수 있습니다."),
	OBSERVATION_FILE_INVALID(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "CSV 파일만 올릴 수 있습니다."),
	INVALID_MONTH(HttpStatus.BAD_REQUEST, "시작월은 올바른 yyyy-MM 형식으로 적어 주세요."),
	COMPANY_WORKBOOK_UNREADABLE(HttpStatus.BAD_REQUEST, "대조표 엑셀(.xlsx)을 읽지 못했습니다."),
	COMPANY_WORKBOOK_ACCESS_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "대조표 파일에 접근하지 못했습니다."),
	COMPANY_TABLE_INVALID(HttpStatus.BAD_REQUEST, "10MiB 이하의 올바른 대조표 엑셀(.xlsx)을 확인해 주세요."),
	COMPANY_TABLE_NOT_FOUND(HttpStatus.NOT_FOUND, "대조표 버전을 찾을 수 없습니다."),
	COMPANY_TABLE_CONFLICT(HttpStatus.CONFLICT, "복원할 대조표와 관련 기준 자료를 확인해 주세요."),
	COMPANY_TABLE_REUPLOAD_REQUIRED(HttpStatus.BAD_REQUEST, "공시 지표는 이전 대조표 파일을 다시 적용해 주세요."),
	INDUSTRY_MAPPING_INVALID(HttpStatus.BAD_REQUEST, "10MiB 이하의 올바른 ISIC5 연계 엑셀(.xlsx)을 확인해 주세요."),
	INDUSTRY_MAPPING_NOT_FOUND(HttpStatus.NOT_FOUND, "국제 업종 연계 버전을 찾을 수 없습니다."),
	INDUSTRY_MAPPING_CONFLICT(HttpStatus.CONFLICT, "현재 업종 목록 또는 복원할 연계 근거를 확인해 주세요."),
	SITE_NOT_FOUND(HttpStatus.NOT_FOUND, "사업장을 찾을 수 없습니다."),
	FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
	// 보고서 조회 범위에 이 계정이 볼 수 없는 비공개 원본 근거가 있다(docs/site-material-surveys.md 분석·근거 연결·권한). 권한은 그대로, 이유만 구분한다
	REPORT_PRIVATE_EVIDENCE(HttpStatus.FORBIDDEN, "이 계정으로 열람할 수 없는 비공개 문서 근거가 포함되어 있어 보고서를 표시하지 않습니다. 고객사 담당자에게 확인을 요청해 주세요."),
	EMAIL_TAKEN(HttpStatus.CONFLICT, "이미 가입된 이메일입니다."),
	ALREADY_ONBOARDED(HttpStatus.CONFLICT, "이미 첫 설정을 마쳤습니다."),
	FRAMEWORK_ALREADY_EXISTS(HttpStatus.CONFLICT, "이미 등록된 공시 기준 코드입니다."),
	FRAMEWORK_NOT_FOUND(HttpStatus.NOT_FOUND, "공시 기준을 찾을 수 없습니다."),
	// 근거 입력(#60): 없는 지표이거나 지금 쓰지 않는 지표
	INDICATOR_NOT_FOUND(HttpStatus.NOT_FOUND, "찾는 근거항목이 없습니다."),
	// 근거 첨부 파일(#60): 없는 번호 · 볼 수 없는 기업의 파일 · 디스크에서 사라진 파일
	UPLOAD_NOT_FOUND(HttpStatus.NOT_FOUND, "파일을 찾을 수 없습니다."),
    MATERIAL_CONFLICT(HttpStatus.CONFLICT, "자료가 변경되었습니다. 다시 조회한 뒤 저장해 주세요."),
    MATERIAL_ANALYSIS_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "이 자료는 원본 열람용이며 문서 분석 대상이 아닙니다."),
	REPORT_EXPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "보고서를 찾을 수 없습니다."),
	REPORT_EXPORT_NOT_READY(HttpStatus.CONFLICT, "아직 내려받을 수 없는 보고서입니다."),
	REPORT_EXPORT_SOURCE_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "보고서 근거와 대응률을 준비하고 있습니다. 잠시 뒤 다시 시도해 주세요."),
	REPORT_EXPORT_FORMAT_NOT_READY(HttpStatus.SERVICE_UNAVAILABLE, "이 보고서 형식은 준비 중입니다."),
	REPORT_EXPORT_PAYMENT_REQUIRED(HttpStatus.PAYMENT_REQUIRED, "유료 플랜에서 보고서를 내보낼 수 있습니다."),
	// 보고서 내보내기(#163): 사업장이 0곳인 기업은 빈 보고서가 만들어지지 않게 막는다
	REPORT_EXPORT_NO_SITE(HttpStatus.CONFLICT, "사업장을 먼저 등록해 주세요."),
    PDF_ANALYSIS_NOT_FOUND(HttpStatus.NOT_FOUND, "분석 결과를 찾을 수 없습니다."),
    PDF_RANGE_ALREADY_REGISTERED(HttpStatus.CONFLICT, "이 후보에서 이미 다른 범위를 공시 근거로 등록했습니다."),
    PDF_ANALYSIS_DEFINITION_CHANGED(HttpStatus.CONFLICT, "공시 지표 정의가 바뀌었습니다. 현재 정의로 다시 분석한 뒤 등록해 주세요."),
    PDF_ANALYSIS_VERSION_CHANGED(HttpStatus.CONFLICT, "분석기 버전이 바뀌었습니다. 현재 버전으로 다시 분석한 뒤 등록해 주세요."),
    UPLOAD_PAGE_NOT_FOUND(HttpStatus.NOT_FOUND, "PDF 페이지를 찾을 수 없습니다."),
    COMPANY_REVIEW_NOT_FOUND(HttpStatus.NOT_FOUND, "회사 자료 검토를 찾을 수 없습니다."),
    COMPANY_REVIEW_BUSY(HttpStatus.CONFLICT, "이 회사의 다른 자료 검토가 진행 중입니다."),
	// 업로드 경로와 파일 형식에 따른 크기 상한 초과
	UPLOAD_TOO_LARGE(HttpStatus.PAYLOAD_TOO_LARGE, "파일 크기가 업로드 한도를 초과했습니다."),
	// 근거 첨부 파일(#60): 받을 수 있는 형식이 아니거나 내용이 확장자와 맞지 않음
	UPLOAD_TYPE_INVALID(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "CSV · XLSX · PDF · Word 파일만 올릴 수 있습니다."),
	// 공백 · 밑줄 · 가운뎃점만으로 된 코드는 지표 엑셀 검사가 어떤 칸과도 맞출 수 없어 등록 단계에서 막는다.
	FRAMEWORK_CODE_INVALID(HttpStatus.BAD_REQUEST, "공시 기준 코드에는 공백 · 밑줄(_) · 가운뎃점(·) 말고 다른 글자가 하나 이상 있어야 합니다."),
	// 지표 엑셀 검사는 대소문자 · 공백 · 밑줄 · 가운뎃점을 무시하고 코드를 맞추므로, 그것만 다른 코드는 같은 코드로 본다.
	FRAMEWORK_CODE_CONFLICT(HttpStatus.CONFLICT, "이미 등록된 공시 기준 코드와 대소문자 · 공백 · 밑줄(_) · 가운뎃점(·)만 다른 코드는 등록할 수 없습니다."),
	// Redis·DB 같은 저장소 장애일 때 쓰는 코드 (뼈대: 아직 어떤 핸들러도 이 코드로 바꾸지 않는다)
	SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "잠시 뒤에 다시 시도해 주세요.");

	private final HttpStatus status;
	private final String message;
}
