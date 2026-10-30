package kr.terre.domain.project.presentation;

import kr.terre.domain.project.model.Project;

public record ProjectResponse(long id, long orgId, String orgName, String regionCode, String regionName,
                              String startMonth, String lastRecordMonth, long records) {
    static ProjectResponse from(Project project) {
        return new ProjectResponse(project.id(), project.orgId(), project.orgName(), project.regionCode(),
                project.regionName(), project.startMonth(), project.lastRecordMonth(), project.records());
    }
}
