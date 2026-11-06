package kr.terre.domain.member.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Optional;
import kr.terre.TerreProperties;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.RefreshLookup;
import kr.terre.domain.member.model.TokenStore;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.token.AccessTokenIssuer;
import kr.terre.global.security.token.IssuedAccessToken;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class LoginSessionServiceTest {

	// 테스트용 가짜 값: 회원 번호와 "클라이언트가 가진 옛 리프레시 원문"
	private static final long MEMBER_ID = 1L;
	private static final String OLD_REFRESH = "old-refresh-raw-value";

	// 토큰 저장소(Redis 자리)는 Mockito 가짜로 대체한다. 호출 기록을 verify 로 확인할 수 있다.
	@Mock
	TokenStore tokenStore;

	// 회원 조회 포트 가짜
	@Mock
	MemberRepository memberRepository;

	// 액세스 토큰 발급 포트 가짜
	@Mock
	AccessTokenIssuer accessTokenIssuer;

	// 서비스를 만든다. 설정은 리프레시 유효기간(14일)만 쓰므로 나머지는 가짜 값으로 채운다.
	private LoginSessionService newService() {
		TerreProperties props = new TerreProperties("fake-secret", 30, 14, false, "a@x.com", "pw", "up", "http://s", null, null);
		return new LoginSessionService(tokenStore, memberRepository, accessTokenIssuer, props);
	}

	// 원문 → SHA-256 소문자 16진수 문자열(64자). 서비스가 저장소에 넘겨야 하는 해시 모양이다.
	private static String sha256Hex(String raw) throws Exception {
		return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8)));
	}

	@Test
	void 유효한_리프레시면_새_액세스와_새_리프레시를_돌려주고_해시만_저장한다() throws Exception {
		// 준비(Given): 옛 원문의 해시를 소비하면 "정상(VALID), 회원 1번"이 돌아온다
		given(tokenStore.consumeRefresh(sha256Hex(OLD_REFRESH))).willReturn(RefreshLookup.valid(MEMBER_ID, "old-jti"));
		// 준비(Given): 회원 1번은 로그인 가능한 ACTIVE 회원이다
		Member member = new Member(MEMBER_ID, 10L, "user@example.com", "hash", "테스트", MemberRole.CORP, MemberStatus.ACTIVE, true, null, null);
		// 준비(Given): 저장소에서 1번을 찾으면 위 회원이 나온다
		given(memberRepository.findById(MEMBER_ID)).willReturn(Optional.of(member));
		// 준비(Given): 발급기는 jti "new-jti", 유효 30분짜리 액세스 토큰을 돌려준다
		IssuedAccessToken issued = new IssuedAccessToken("new.access.token", "new-jti", Duration.ofMinutes(30));
		// 준비(Given): 회원 번호와 역할 이름("CORP")으로 발급을 요청하면 위 토큰이 나온다
		given(accessTokenIssuer.issue(MEMBER_ID, "CORP")).willReturn(issued);

		// 실행(When): 옛 리프레시 원문으로 새 세션을 요청한다
		LoginSession session = newService().refresh(OLD_REFRESH);

		// 검증(Then): 돌려준 액세스 토큰은 발급기가 만든 그대로여야 한다
		assertThat(session.access()).isEqualTo(issued);
		// 검증(Then): 새 리프레시 원문은 비어 있지 않아야 한다
		assertThat(session.refreshToken()).isNotBlank();
		// 검증(Then): 회전(rotation)이므로 새 원문은 옛 원문과 달라야 한다
		assertThat(session.refreshToken()).isNotEqualTo(OLD_REFRESH);
		// 검증(Then): 새 액세스의 jti 가 허용 목록에 30분 유효로 저장돼야 한다
		verify(tokenStore).saveAccess("new-jti", MEMBER_ID, Duration.ofMinutes(30));
		// 준비(Then 용): 저장소에 넘어간 리프레시 해시를 붙잡을 도구
		ArgumentCaptor<String> savedHash = ArgumentCaptor.forClass(String.class);
		// 검증(Then): 새 리프레시는 새 액세스 jti("new-jti")와 함께 14일 유효로 저장되고, 넘어간 해시를 붙잡는다
		verify(tokenStore).saveRefresh(savedHash.capture(), org.mockito.ArgumentMatchers.eq(MEMBER_ID), org.mockito.ArgumentMatchers.eq("new-jti"), org.mockito.ArgumentMatchers.eq(Duration.ofDays(14)));
		// 검증(Then): 재발급이면 이전 액세스("old-jti")가 폐기돼야 한다(새 jti 가 아니라 이전 jti 여야 한다)
		verify(tokenStore).revokeAccess("old-jti");
		// 검증(Then): 새 액세스("new-jti")는 폐기되면 안 된다
		verify(tokenStore, never()).revokeAccess("new-jti");
		// 검증(Then): 저장된 값은 새 원문 그대로가 아니라 새 원문의 SHA-256 해시여야 한다(원문은 저장하지 않는다)
		assertThat(savedHash.getValue()).isEqualTo(sha256Hex(session.refreshToken()));
	}

	@Test
	void 모르는_리프레시면_INVALID_REFRESH_TOKEN_이고_아무것도_발급하지_않는다() {
		// 준비(Given): 어떤 해시를 소비해도 "모름(UNKNOWN)"이 돌아온다
		given(tokenStore.consumeRefresh(anyString())).willReturn(RefreshLookup.unknown());

		// 실행(When) + 검증(Then): 요청하면 INVALID_REFRESH_TOKEN 예외가 나와야 한다
		assertThatThrownBy(() -> newService().refresh("unknown-raw"))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REFRESH_TOKEN);

		// 검증(Then): 새 액세스 토큰을 발급하지 않았어야 한다
		verify(accessTokenIssuer, never()).issue(anyLong(), anyString());
		// 검증(Then): 새 액세스를 저장하지 않았어야 한다
		verify(tokenStore, never()).saveAccess(anyString(), anyLong(), any());
		// 검증(Then): 새 리프레시를 저장하지 않았어야 한다
		verify(tokenStore, never()).saveRefresh(anyString(), anyLong(), any(), any());
	}

	// 핵심 보안 규칙: 이미 쓴 리프레시가 또 오면 탈취로 보고 그 회원의 모든 토큰을 폐기한다.
	@Test
	void 이미_쓴_리프레시가_다시_오면_그_회원의_토큰을_모두_폐기하고_거절한다() {
		// 준비(Given): 소비하려 하니 "이미 사용됨(REUSED), 회원 1번"이 돌아온다
		given(tokenStore.consumeRefresh(anyString())).willReturn(RefreshLookup.reused(MEMBER_ID, "old-jti"));

		// 실행(When) + 검증(Then): INVALID_REFRESH_TOKEN 예외가 나와야 한다
		assertThatThrownBy(() -> newService().refresh(OLD_REFRESH))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REFRESH_TOKEN);

		// 검증(Then): 탈취 가능성이 있으므로 1번 회원의 토큰을 전부 폐기했어야 한다
		verify(tokenStore).revokeAll(MEMBER_ID);
		// 검증(Then): 새 액세스 토큰은 발급하지 않았어야 한다
		verify(accessTokenIssuer, never()).issue(anyLong(), anyString());
	}

	@Test
	void 리프레시가_유효해도_회원이_정지됐으면_토큰을_모두_폐기하고_ACCOUNT_DISABLED() {
		// 준비(Given): 리프레시 자체는 정상(VALID, 회원 1번)이다
		given(tokenStore.consumeRefresh(anyString())).willReturn(RefreshLookup.valid(MEMBER_ID, "old-jti"));
		// 준비(Given): 하지만 회원은 DISABLED(정지) 상태다
		Member disabled = new Member(MEMBER_ID, 10L, "user@example.com", "hash", "테스트", MemberRole.CORP, MemberStatus.DISABLED, true, null, null);
		// 준비(Given): 저장소에서 1번을 찾으면 정지된 회원이 나온다
		given(memberRepository.findById(MEMBER_ID)).willReturn(Optional.of(disabled));

		// 실행(When) + 검증(Then): ACCOUNT_DISABLED 예외가 나와야 한다(LoginService 와 같은 매핑)
		assertThatThrownBy(() -> newService().refresh(OLD_REFRESH))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.ACCOUNT_DISABLED);

		// 검증(Then): 정지된 회원이 남은 토큰을 쓰지 못하도록 전부 폐기했어야 한다
		verify(tokenStore).revokeAll(MEMBER_ID);
		// 검증(Then): 새 액세스 토큰은 발급하지 않았어야 한다
		verify(accessTokenIssuer, never()).issue(anyLong(), anyString());
		// 검증(Then): 새 리프레시도 저장하지 않았어야 한다
		verify(tokenStore, never()).saveRefresh(anyString(), anyLong(), any(), any());
	}

	@Test
	void 세션을_시작하면_새_액세스와_리프레시를_만들어_해시만_저장한다() throws Exception {
		// 준비(Given): 로그인에 성공한 ACTIVE 회원 1번이다
		Member member = new Member(MEMBER_ID, 10L, "user@example.com", "hash", "테스트", MemberRole.CORP, MemberStatus.ACTIVE, true, null, null);
		// 준비(Given): 발급기는 jti "start-jti", 유효 30분짜리 액세스 토큰을 돌려준다
		IssuedAccessToken issued = new IssuedAccessToken("start.access.token", "start-jti", Duration.ofMinutes(30));
		// 준비(Given): 회원 번호와 역할 이름("CORP")으로 발급을 요청하면 위 토큰이 나온다
		given(accessTokenIssuer.issue(MEMBER_ID, "CORP")).willReturn(issued);

		// 실행(When): 회원으로 세션을 시작한다
		LoginSession session = newService().start(member);

		// 검증(Then): 돌려준 액세스 토큰은 발급기가 만든 그대로여야 한다
		assertThat(session.access()).isEqualTo(issued);
		// 검증(Then): 리프레시 원문은 비어 있지 않아야 한다(사용자에게 줄 값이다)
		assertThat(session.refreshToken()).isNotBlank();
		// 검증(Then): 새 액세스의 jti 가 허용 목록에 30분 유효로 저장돼야 한다
		verify(tokenStore).saveAccess("start-jti", MEMBER_ID, Duration.ofMinutes(30));
		// 준비(Then 용): 저장소에 넘어간 리프레시 해시를 붙잡을 도구
		ArgumentCaptor<String> savedHash = ArgumentCaptor.forClass(String.class);
		// 검증(Then): 리프레시는 새 액세스 jti("start-jti")와 함께 14일 유효로 저장되고, 넘어간 해시를 붙잡는다
		verify(tokenStore).saveRefresh(savedHash.capture(), org.mockito.ArgumentMatchers.eq(MEMBER_ID), org.mockito.ArgumentMatchers.eq("start-jti"), org.mockito.ArgumentMatchers.eq(Duration.ofDays(14)));
		// 검증(Then): 저장된 값은 원문이 아니라 원문의 SHA-256 해시여야 한다(원문은 저장하지 않는다)
		assertThat(savedHash.getValue()).isEqualTo(sha256Hex(session.refreshToken()));
	}

	@Test
	void 세션을_두_번_시작하면_리프레시_원문이_서로_다르다() {
		// 준비(Given): ACTIVE 회원 1번이다
		Member member = new Member(MEMBER_ID, 10L, "user@example.com", "hash", "테스트", MemberRole.CORP, MemberStatus.ACTIVE, true, null, null);
		// 준비(Given): 발급기는 어떤 요청에도 액세스 토큰을 돌려준다
		given(accessTokenIssuer.issue(MEMBER_ID, "CORP"))
				.willReturn(new IssuedAccessToken("a.b.c", "some-jti", Duration.ofMinutes(30)));
		// 준비(Given): 서비스 하나를 만들어 두 번 쓴다
		LoginSessionService service = newService();

		// 실행(When): 같은 회원으로 세션을 두 번 시작한다
		LoginSession first = service.start(member);
		// 실행(When): 두 번째 시작
		LoginSession second = service.start(member);

		// 검증(Then): 리프레시는 난수라서 두 원문이 같으면 안 된다(같으면 다른 기기 세션이 섞인다)
		assertThat(first.refreshToken()).isNotEqualTo(second.refreshToken());
	}

	@Test
	void 로그아웃하면_액세스_jti_를_폐기하고_리프레시는_해시로_소비해_지운다() throws Exception {
		// 준비(Given): 소비 결과는 쓰지 않지만, 호출될 때 null 이 아닌 값이 돌아오게 해 둔다
		given(tokenStore.consumeRefresh(sha256Hex(OLD_REFRESH))).willReturn(RefreshLookup.valid(MEMBER_ID, "old-jti"));

		// 실행(When): 액세스 jti "jti-1" 과 리프레시 원문으로 로그아웃한다
		newService().logout("jti-1", OLD_REFRESH);

		// 검증(Then): 액세스는 허용 목록에서 지워져야 한다(그래야 남은 유효시간 동안에도 못 쓴다)
		verify(tokenStore).revokeAccess("jti-1");
		// 검증(Then): 리프레시는 원문이 아니라 SHA-256 해시로 소비해 지워져야 한다
		verify(tokenStore).consumeRefresh(sha256Hex(OLD_REFRESH));
	}

	@Test
	void 로그아웃하면_액세스_jti_가_없어도_리프레시와_함께_발급된_액세스를_폐기한다() throws Exception {
		// 준비(Given): 리프레시를 소비하면 "이 리프레시와 함께 발급된 액세스 jti 는 linked-jti" 가 돌아온다
		given(tokenStore.consumeRefresh(sha256Hex(OLD_REFRESH))).willReturn(RefreshLookup.valid(MEMBER_ID, "linked-jti"));

		// 실행(When): 액세스 jti 는 모르는(null) 채 리프레시 원문만으로 로그아웃한다(예: 회원이 정지돼 액세스 인증이 거절된 경우)
		newService().logout(null, OLD_REFRESH);

		// 검증(Then): 함께 발급된 액세스(linked-jti)도 허용 목록에서 지워야 한다(그래야 다시 활성화돼도 옛 액세스를 못 쓴다)
		verify(tokenStore).revokeAccess("linked-jti");
	}

	@Test
	void 로그아웃에_넘길_토큰이_둘_다_없으면_예외_없이_저장소를_부르지_않는다() {
		// 실행(When): 쿠키가 없는 로그아웃이라 둘 다 null 이다
		newService().logout(null, null);

		// 검증(Then): 폐기할 것이 없으니 저장소는 한 번도 불리면 안 된다
		verifyNoInteractions(tokenStore);
	}
}
