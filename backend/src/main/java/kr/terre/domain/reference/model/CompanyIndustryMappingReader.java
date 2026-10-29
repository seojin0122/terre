package kr.terre.domain.reference.model;

import java.io.InputStream;

/** 압력 대조표와 별개인 공식 연계 파일을 같은 내부 매핑 모델로 읽는다. */
public interface CompanyIndustryMappingReader {
    IndustryMappingWorkbook read(InputStream input);
}
