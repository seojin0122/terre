package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.AdminOrgRow;
import kr.terre.renewal.admin.dto.AdminOrgUpdate;
import kr.terre.renewal.admin.dto.AdminUserRow;
import kr.terre.renewal.admin.dto.AdminUserUpdate;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 계정 관리: 계정 · 기업(관리자만: SecurityConfig 의 /api/v1/renewal/admin/**) */
@RestController
@RequestMapping("/api/v1/renewal/admin")
public class AdminAccountController {

    private final AdminAccountService service;
    private final CurrentUser current;

    public AdminAccountController(AdminAccountService service, CurrentUser current) {
        this.service = service;
        this.current = current;
    }

    @GetMapping("/users")
    public List<AdminUserRow> users(@RequestParam(required = false) String role, @RequestParam(required = false) String status) {
        return service.users(role, status);
    }

    @PutMapping("/users/{id}")
    public AdminUserRow updateUser(@PathVariable long id, @RequestBody AdminUserUpdate req) {
        return service.updateUser(current.actor(), id, req);
    }

    @GetMapping("/orgs")
    public List<AdminOrgRow> orgs() {
        return service.orgs();
    }

    @PutMapping("/orgs/{id}")
    public AdminOrgRow updateOrg(@PathVariable long id, @RequestBody AdminOrgUpdate req) {
        return service.updateOrg(id, req);
    }
}
