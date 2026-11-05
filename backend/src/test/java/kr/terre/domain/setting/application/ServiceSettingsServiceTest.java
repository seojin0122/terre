package kr.terre.domain.setting.application;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Map;
import java.math.BigDecimal;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.setting.model.ServiceSettingsRepository;
import kr.terre.domain.species.application.SpeciesDisplaySettings;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ServiceSettingsServiceTest {
    private final ServiceSettingsRepository repository=mock(ServiceSettingsRepository.class);
    private final Settings settings=mock(Settings.class);
    private final SpeciesDisplaySettings species=mock(SpeciesDisplaySettings.class);
    private final ServiceSettingsService service=new ServiceSettingsService(repository,settings,species,new ObjectMapper());
    @Test void 웹보안밖에서_불러도_관리자외에는_조회와변경을_거절한다() {
        for (Actor actor:List.of(new Actor(1,MemberRole.CORP,1L),new Actor(2,MemberRole.CONSULTANT,null))) {
            assertThatThrownBy(()->service.get(actor)).isInstanceOfSatisfying(CustomException.class,
                    ex->assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
            assertThatThrownBy(()->service.update(actor,true,List.of("FIRST"),BigDecimal.valueOf(3),Map.of())).isInstanceOfSatisfying(CustomException.class,
                    ex->assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        }
        verifyNoInteractions(repository,settings,species);
    }
    @Test void 무료열람_값을_생략하면_아무설정도_저장하지않는다() {
        assertThatThrownBy(()->service.update(new Actor(3,MemberRole.ADMIN,null),null,List.of("FIRST"),BigDecimal.valueOf(3),Map.of()))
                .isInstanceOfSatisfying(CustomException.class,ex->assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_REQUEST));
        verifyNoInteractions(repository,settings,species);
    }
}
