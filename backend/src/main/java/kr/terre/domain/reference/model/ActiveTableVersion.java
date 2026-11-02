package kr.terre.domain.reference.model;

import java.time.Instant;
import java.time.LocalDate;

/** 대조표 버전 하나의 지금 활성 메타데이터. ISIC5 연결처럼 {@link CompanyTableKind}에 없는 별도 계열도 포함한다. */
public record ActiveTableVersion(long id, String kind, String label, Instant uploadedAt, String dataVersion, LocalDate refDate) {}
