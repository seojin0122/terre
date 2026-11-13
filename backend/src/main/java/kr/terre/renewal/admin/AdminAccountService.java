package kr.terre.renewal.admin;

import kr.terre.renewal.admin.AdminAccountRepository.UserState;
import kr.terre.renewal.admin.dto.AdminOrgRow;
import kr.terre.renewal.admin.dto.AdminOrgUpdate;
import kr.terre.renewal.admin.dto.AdminUserRow;
import kr.terre.renewal.admin.dto.AdminUserUpdate;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

/**
 * 계정 관리(기능명세 32행): 가입자 목록, 컨설턴트 권한 부여 · 회수(역할 바꾸기), 계정 정지,
 * 기업의 실행 계약 상태(모니터링 접근용)와 플랜(결제 기능이 없어 결제 · 상담 뒤 관리자가 바꾼다).
 * 정지 · 역할은 요청마다 계정을 다시 읽어서 바로 적용된다.
 */
@Service
public class AdminAccountService {

    static final Set<String> ROLES = Set.of("CORP", "CONSULTANT", "ADMIN");
    static final Set<String> STATUS = Set.of("PENDING", "ACTIVE", "DISABLED");
    static final Set<String> PLANS = Set.of("FREE", "PRO");
    static final Set<String> CONTRACTS = Set.of("NONE", "ACTIVE", "ENDED");

    private final AdminAccountRepository repo;

    public AdminAccountService(AdminAccountRepository repo) {
        this.repo = repo;
    }

    public List<AdminUserRow> users(String role, String status) {
        if (role != null && !ROLES.contains(role) || status != null && !STATUS.contains(status)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "역할 · 상태 값을 확인해 주세요");
        }
        return repo.users(role, status);
    }

    /** 역할 · 상태 바꾸기. 내 관리자 권한을 빼거나 나를 정지할 수 없고, 사용 중인 마지막 관리자는 바꿀 수 없다 */
    @Transactional
    public AdminUserRow updateUser(Actor admin, long id, AdminUserUpdate req) {
        if (!"ADMIN".equals(admin.role())) {
            throw new ApiException(HttpStatus.FORBIDDEN, "관리자만 계정을 변경할 수 있습니다");
        }
        repo.lockAccountChanges();
        UserState u = repo.user(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "계정이 없습니다"));
        if (req.role() != null && !ROLES.contains(req.role()) || req.status() != null && !STATUS.contains(req.status())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "역할 · 상태 값을 확인해 주세요");
        }
        if ("PENDING".equals(req.status())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "기존 계정을 가입 대기로 되돌릴 수 없습니다");
        }
        if ("PENDING".equals(u.status()) && req.role() != null && !"CORP".equals(req.role())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "가입 승인 후 역할을 변경해 주세요");
        }
        boolean losesAdmin = "ADMIN".equals(u.role()) && "ACTIVE".equals(u.status())
                && (req.role() != null && !"ADMIN".equals(req.role()) || "DISABLED".equals(req.status()));
        if (id == admin.userId() && losesAdmin) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "내 관리자 권한을 빼거나 내 계정을 정지할 수 없습니다");
        }
        if (losesAdmin && repo.activeAdmins() <= 1) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "사용 중인 관리자가 한 명은 있어야 합니다");
        }
        if ("CORP".equals(req.role()) && repo.userRow(id).orElseThrow().orgId()==null) {
            throw new ApiException(HttpStatus.BAD_REQUEST,"소속 기업이 없는 계정은 기업 담당자로 변경할 수 없습니다");
        }
        if (req.role() != null) {
            repo.updateRole(id, req.role());
        }
        if (req.status() != null) {
            repo.updateStatus(id, req.status());
        }
        return repo.userRow(id).orElseThrow();
    }

    public List<AdminOrgRow> orgs() {
        return repo.orgs();
    }

    @Transactional
    public AdminOrgRow updateOrg(long id, AdminOrgUpdate req) {
        repo.org(id).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "기업이 없습니다"));
        if (req.plan() != null && !PLANS.contains(req.plan())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "플랜은 FREE 또는 PRO 입니다");
        }
        if (req.contractStatus() != null && !CONTRACTS.contains(req.contractStatus())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "실행 계약 상태는 NONE · ACTIVE · ENDED 중 하나입니다");
        }
        if (req.plan() != null) {
            repo.updatePlan(id, req.plan());
        }
        if (req.contractStatus() != null) {
            repo.updateContract(id, req.contractStatus());
        }
        return repo.org(id).orElseThrow();
    }
}
