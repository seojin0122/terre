package kr.terre.renewal.material;

import java.util.Set;

/** 사업장 자료 종류와 파일 역할 · 상태. DOCUMENT 는 지속가능경영보고서 같은 일반 문서(AI 문서 분석 대상) */
public final class MaterialKinds {
    public static final String POST_EIA = "POST_EIA", IBAT = "IBAT", WWF_BRF = "WWF_BRF", DOCUMENT = "DOCUMENT";
    static final Set<String> ALL = Set.of(POST_EIA, IBAT, WWF_BRF, DOCUMENT);

    public static final String ORIGINAL = "ORIGINAL", SOURCE_XLSX = "SOURCE_XLSX", VIEW_PDF = "VIEW_PDF";

    static final String REGISTERED = "REGISTERED", EXTRACTED = "EXTRACTED", EXTRACT_FAILED = "EXTRACT_FAILED", MANUAL = "MANUAL";

    private MaterialKinds() {
    }
}
