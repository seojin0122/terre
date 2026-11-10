package kr.terre.renewal.project;

import kr.terre.domain.project.application.ProjectCommand;

public record ProjectRequest(Long orgId, String regionCode, String startMonth) {
    ProjectCommand toCommand() {
        return new ProjectCommand(orgId, regionCode, startMonth);
    }
}
