package kr.terre.domain.project.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.project.model.Project;
import kr.terre.domain.project.model.ProjectRepository;
import kr.terre.domain.project.model.StartMonth;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ProjectServiceTest {
    private static final Actor CONSULTANT = new Actor(5, MemberRole.CONSULTANT, null);
    @Mock ProjectRepository projects;
    @InjectMocks ProjectService service;

    @Test
    void 검증한_고객과_읍면동과_요청자의_번호를_저장한다() {
        when(projects.lockActiveCustomer(10)).thenReturn(true);
        when(projects.isEmd("11001")).thenReturn(true);
        var stored = new Project(1, 10, "가상 기업", "11001", "가상동", "2026-10", null, 0);
        when(projects.create(10, "11001", new StartMonth("2026-10"), 5)).thenReturn(stored);
        assertThat(service.create(CONSULTANT, new ProjectCommand(10L, " 11001 ", "2026-10"))).isEqualTo(stored);
    }

    @Test
    void 잘못된_월은_저장소를_부르기_전에_거절한다() {
        assertCode(new ProjectCommand(10L, "11001", "2026-13"), ErrorCode.INVALID_MONTH);
        verify(projects, never()).lockActiveCustomer(anyLong());
        verifyNoCreate();
    }

    @Test
    void 계약이_활성이_아니면_저장하지_않는다() {
        assertCode(new ProjectCommand(10L, "11001", "2026-10"), ErrorCode.CUSTOMER_NOT_ACTIVE);
        verify(projects, never()).isEmd(anyString());
        verifyNoCreate();
    }

    @Test
    void 고객_번호가_없거나_음수면_저장하지_않는다() {
        assertCode(new ProjectCommand(null, "11001", "2026-10"), ErrorCode.CUSTOMER_NOT_ACTIVE);
        assertCode(new ProjectCommand(-1L, "11001", "2026-10"), ErrorCode.CUSTOMER_NOT_ACTIVE);
        verify(projects, never()).lockActiveCustomer(anyLong());
        verifyNoCreate();
    }

    @Test
    void 읍면동이_아니면_저장하지_않는다() {
        when(projects.lockActiveCustomer(10)).thenReturn(true);
        assertCode(new ProjectCommand(10L, "11001", "2026-10"), ErrorCode.INVALID_REQUEST);
        verifyNoCreate();
    }

    private void assertCode(ProjectCommand command, ErrorCode code) {
        assertThatThrownBy(() -> service.create(CONSULTANT, command)).isInstanceOfSatisfying(CustomException.class,
                exception -> assertThat(exception.getErrorCode()).isEqualTo(code));
    }

    private void verifyNoCreate() {
        verify(projects, never()).create(anyLong(), anyString(), any(), anyLong());
    }
}
