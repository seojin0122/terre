package kr.terre.renewal;

/** 기존 운영 환경에서 읽는 자료·분석 설정. 키 원문은 이 객체나 응답에 보관하지 않는다. */
public record RenewalProperties(String uploadDir, String screeningUrl, String llmModel,
        boolean docAnalysisEnabled, String ocrWorkerToken) {}
