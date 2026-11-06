package kr.terre.domain.project.application;

import java.util.List;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.project.model.Project;
import kr.terre.domain.project.model.ProjectCustomer;
import kr.terre.domain.project.model.ProjectRepository;
import kr.terre.domain.project.model.StartMonth;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {
    private final ProjectRepository projects;

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public List<Project> list(Actor actor) {
        return projects.findActiveProjects();
    }

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public List<ProjectCustomer> customers(Actor actor) {
        return projects.findActiveCustomers();
    }

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional
    public Project create(Actor actor, ProjectCommand command) {
        StartMonth month;
        try {
            month = new StartMonth(command.startMonth());
        } catch (IllegalArgumentException exception) {
            throw new CustomException(ErrorCode.INVALID_MONTH, exception.getMessage());
        }
        if (command.orgId() == null || command.orgId() <= 0 || !projects.lockActiveCustomer(command.orgId())) {
            throw new CustomException(ErrorCode.CUSTOMER_NOT_ACTIVE);
        }
        String region = command.regionCode() == null ? "" : command.regionCode().trim();
        if (!region.matches("[0-9]{2,20}") || !projects.isEmd(region)) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "대상지는 존재하는 읍면동으로 골라 주세요.");
        }
        return projects.create(command.orgId(), region, month, actor.memberId());
    }
}
