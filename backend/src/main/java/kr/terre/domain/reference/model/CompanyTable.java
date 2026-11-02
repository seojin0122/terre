package kr.terre.domain.reference.model;

import java.util.List;

public record CompanyTable(CompanyTableKind kind, long rows, List<CompanyTableVersion> versions) {
    public CompanyTable { versions = List.copyOf(versions); }
}
