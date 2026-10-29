package kr.terre.domain.reference.model;

/** 고유 국제 업종 후보 수에 따른 연결 상태. */
public enum IndustryMappingStatus {
	AUTO_MAPPED,
	REQUIRES_ACTIVITY_DETAIL,
	UNMAPPED;

	public static IndustryMappingStatus forCandidateCount(int count) {
		if (count < 0) throw new IllegalArgumentException("후보 수는 음수일 수 없습니다");
		return count == 0 ? UNMAPPED : count == 1 ? AUTO_MAPPED : REQUIRES_ACTIVITY_DETAIL;
	}
}
