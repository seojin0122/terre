package kr.terre.domain.assessment.model;

import java.util.Map;

/** 새 진단이 사용한 버전만 기록한다. 기존 진단을 갱신하는 포트는 제공하지 않는다. */
public interface AssessmentVersionRepository {
    long transactionId();
    boolean recordFresh(long assessmentId, Map<String, Long> versions);
}
