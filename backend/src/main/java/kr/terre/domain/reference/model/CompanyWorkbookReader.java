package kr.terre.domain.reference.model;

import java.io.InputStream;

/** 엑셀 읽기 포트. 파일 열기와 POI 처리는 infrastructure가 맡는다. */
public interface CompanyWorkbookReader {
    WorkbookValidationResult read(InputStream input);
}
