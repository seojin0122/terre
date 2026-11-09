package kr.terre.domain.project.application;

import java.util.List;
import java.util.Optional;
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

    /**
     * 다른 도메인이 프로젝트에서 읽는 것만 담은 값. 프로젝트 전체를 넘기지 않아, 나중에 Project 의
     * 칸이 바뀌어도 바깥 도메인이 흔들리지 않는다.
     *
     * @param orgId      프로젝트를 맡은 기업 번호
     * @param regionCode 대상 지역(읍면동) 코드
     */
    public record Target(long orgId, String regionCode) {}

    /**
     * 프로젝트의 기업·지역. 그 번호의 프로젝트가 없으면 빈 Optional.
     * 다른 도메인(생물종 등)은 프로젝트 정보를 이 메서드로만 읽는다.
     *
     * <p><b>스스로 권한을 보지 않는다.</b> {@code Actor} 를 받지 않아 {@code @RequireRole} 을 붙일 수
     * 없다. 반드시 역할 검사가 걸린 메서드 안에서만 불러야 한다 — 지금 부르는 곳은
     * {@code DocumentCandidateService.upload}({@code @RequireRole(CONSULTANT, ADMIN)}) 하나다.
     * 권한을 여기서 또 보면 같은 검사가 두 곳에 흩어진다.
     *
     * <p>새로 부르는 곳을 만들 때는 그 메서드에 역할 검사가 있는지 먼저 확인한다.
     */
    public Optional<Target> targetOf(long projectId) {
        return projects.find(projectId).map(p -> new Target(p.orgId(), p.regionCode()));
    }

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
