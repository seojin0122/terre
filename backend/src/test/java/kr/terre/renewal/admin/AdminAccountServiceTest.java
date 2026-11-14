package kr.terre.renewal.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

import java.util.Optional;
import kr.terre.renewal.admin.dto.AdminUserRow;
import kr.terre.renewal.admin.dto.AdminUserUpdate;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** 관리자 메뉴 연결 후에도 계정 권한 변경의 기존 보호 조건을 유지한다. DB를 사용하지 않는다. */
class AdminAccountServiceTest {
    private final AdminAccountRepository repo = mock(AdminAccountRepository.class);
    private final AdminAccountService service = new AdminAccountService(repo);
    private final Actor admin = new Actor(1, "ADMIN", null, "FREE", "admin@example.invalid", "검증 관리자", false);

    @Test
    void nonAdminCannotChangeRoles() {
        Actor consultant = new Actor(2, "CONSULTANT", null, "FREE", "consultant@example.invalid", "검증 컨설턴트", false);
        assertThatThrownBy(() -> service.updateUser(consultant, 3, new AdminUserUpdate("ADMIN", null)))
                .isInstanceOfSatisfying(ApiException.class, error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(repo);
    }

    @Test
    void roleChangeKeepsStatusAndTargetIdentity() {
        when(repo.user(3)).thenReturn(Optional.of(new AdminAccountRepository.UserState(3, "CORP", "ACTIVE")));
        AdminUserRow changed = new AdminUserRow(3, "member@example.invalid", "대상 계정", 20L, "대상 기업", "CONSULTANT", "ACTIVE", null, "2026-11-12");
        when(repo.userRow(3)).thenReturn(Optional.of(changed));
        assertThat(service.updateUser(admin, 3, new AdminUserUpdate("CONSULTANT", null))).isEqualTo(changed);
        verify(repo).updateRole(3, "CONSULTANT");
        verify(repo, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void adminCannotRemoveOwnRoleOrSuspendOwnAccount() {
        when(repo.user(1)).thenReturn(Optional.of(new AdminAccountRepository.UserState(1, "ADMIN", "ACTIVE")));
        for (AdminUserUpdate request : new AdminUserUpdate[] {new AdminUserUpdate("CORP", null), new AdminUserUpdate(null, "DISABLED")}) {
            assertThatThrownBy(() -> service.updateUser(admin, 1, request)).isInstanceOf(ApiException.class);
        }
        verify(repo, never()).updateRole(anyLong(), anyString());
        verify(repo, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void lastActiveAdminCannotBeDemoted() {
        when(repo.user(3)).thenReturn(Optional.of(new AdminAccountRepository.UserState(3, "ADMIN", "ACTIVE")));
        when(repo.activeAdmins()).thenReturn(1);
        assertThatThrownBy(() -> service.updateUser(admin, 3, new AdminUserUpdate("CONSULTANT", null)))
                .isInstanceOf(ApiException.class).hasMessageContaining("한 명");
        verify(repo, never()).updateRole(anyLong(), anyString());
    }

    @Test
    void roleCountAndWriteShareTheSameSerializedTransactionOrder() {
        when(repo.user(3)).thenReturn(Optional.of(new AdminAccountRepository.UserState(3, "ADMIN", "ACTIVE")));
        when(repo.activeAdmins()).thenReturn(2);
        when(repo.userRow(3)).thenReturn(Optional.of(new AdminUserRow(3,"qa@example.invalid","대상",null,null,"CONSULTANT","ACTIVE",null,"2026-11-12")));
        service.updateUser(admin,3,new AdminUserUpdate("CONSULTANT",null));
        var order=inOrder(repo);
        order.verify(repo).lockAccountChanges();order.verify(repo).user(3);order.verify(repo).activeAdmins();order.verify(repo).updateRole(3,"CONSULTANT");
    }

    @Test
    void pendingAccountCannotReceiveStaffRoleBeforeApproval() {
        when(repo.user(3)).thenReturn(Optional.of(new AdminAccountRepository.UserState(3, "CORP", "PENDING")));
        assertThatThrownBy(() -> service.updateUser(admin, 3, new AdminUserUpdate("ADMIN", "ACTIVE")))
                .isInstanceOf(ApiException.class).hasMessageContaining("승인 후");
        verify(repo, never()).updateRole(anyLong(), anyString());
        verify(repo, never()).updateStatus(anyLong(), anyString());
    }

    @Test
    void unsupportedRoleDoesNotChangeAccount() {
        when(repo.user(3)).thenReturn(Optional.of(new AdminAccountRepository.UserState(3, "CORP", "ACTIVE")));
        assertThatThrownBy(() -> service.updateUser(admin, 3, new AdminUserUpdate("OWNER", null)))
                .isInstanceOf(ApiException.class);
        verify(repo, never()).updateRole(anyLong(), anyString());
    }
    @Test
    void staffAccountWithoutOrganizationCannotBecomeUnusableCorpAccount() {
        when(repo.user(3)).thenReturn(Optional.of(new AdminAccountRepository.UserState(3,"CONSULTANT","ACTIVE")));
        when(repo.userRow(3)).thenReturn(Optional.of(new AdminUserRow(3,"qa@example.invalid","검토자",null,null,"CONSULTANT","ACTIVE",null,"2026-11-12")));
        assertThatThrownBy(()->service.updateUser(admin,3,new AdminUserUpdate("CORP",null)))
                .isInstanceOf(ApiException.class).hasMessageContaining("소속 기업");
        verify(repo,never()).updateRole(anyLong(),anyString());
    }
}
