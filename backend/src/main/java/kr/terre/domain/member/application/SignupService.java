package kr.terre.domain.member.application;

import java.util.Locale;
import kr.terre.domain.member.model.DuplicateEmailException;
import kr.terre.domain.member.model.Member;
import kr.terre.domain.member.model.MemberRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.member.model.MemberStatus;
import kr.terre.domain.member.model.PasswordHasher;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 가입 유스케이스. 새 기업과 바로 쓸 수 있는(ACTIVE) 회원을 만들고, 같은 트랜잭션 안에서 로그인 세션까지 시작한다. */
@Service
@RequiredArgsConstructor
public class SignupService {

	private final OrganizationService organizationService;
	private final MemberRepository memberRepository;
	private final PasswordHasher passwordHasher;
	// 가입 직후 로그인 세션(액세스 + 리프레시)을 시작한다. 세션 저장(Redis)이 실패하면 가입도 함께 취소하려고 여기서 부른다
	private final LoginSessionService loginSessionService;

	// member.email 칸의 길이(글자 수)
	private static final int MAX_EMAIL_LENGTH = 320;

	/**
	 * 기업 저장 · 회원 저장 · 로그인 세션 시작을 한 트랜잭션으로 묶는다.
	 * 세션 저장(Redis)이 실패해 예외가 나가면 앞서 만든 기업과 회원도 함께 취소되어, 같은 정보로 다시 가입할 수 있다.
	 */
	@Transactional
	public SignupResult signup(SignupRequest request) {
		// 1) 이메일 앞뒤 공백을 지우고 소문자로 맞춘다. " User@Example.COM " -> "user@example.com"
		String email = request.email().trim().toLowerCase(Locale.ROOT);
		// 1-1) 소문자로 바꾸면 글자 수가 늘어나는 문자(예: İ → i + 결합 점)가 있어서, 바꾼 뒤의 길이가 DB 한도(320자)를 넘으면 400 으로 거절한다
		if (email.length() > MAX_EMAIL_LENGTH) {
			throw new CustomException(ErrorCode.INVALID_REQUEST, "이메일은 320자 이하여야 합니다.");
		}
		// 2) 같은 이메일 회원이 이미 있으면(findByEmail 이 값이 든 Optional 을 돌려주면) EMAIL_TAKEN(409)으로 거절한다.
		//    해시 · 기업 생성 · 회원 저장보다 앞이라, 거절되면 아무것도 만들어지지 않는다
		if (memberRepository.findByEmail(email).isPresent()) {
			throw new CustomException(ErrorCode.EMAIL_TAKEN);
		}
		// 3) 비밀번호 원문은 저장하지 않고 해시로 바꾼다
		String passwordHash = passwordHasher.hash(request.password());
		// 4) 새 기업을 만들고 기업 번호를 받는다
		long orgId = organizationService.createOrganization(request.orgName());
		// 5) 기업 담당자(CORP) · 가입하면 바로 쓸 수 있는 ACTIVE · 첫 설정 전(false) 회원을 만든다. 부서·유형은 첫 설정에서 채운다
		Member member = new Member(null, orgId, email, passwordHash, request.name(), MemberRole.CORP,
				MemberStatus.ACTIVE, false, null, null);
		Member saved;
		try {
			// 6) 저장하고, 번호가 매겨진 회원을 받는다
			saved = memberRepository.save(member);
		} catch (DuplicateEmailException e) {
			// 7) 동시 가입으로 2)의 확인은 통과했지만 저장 때 중복이 드러나는 경우: 같은 EMAIL_TAKEN(409)으로 거절한다.
			//    예외가 트랜잭션 밖으로 나가므로 앞서 만든 기업 저장도 함께 취소된다
			throw new CustomException(ErrorCode.EMAIL_TAKEN);
		}
		// 8) 아직 트랜잭션이 끝나기 전에 로그인 세션을 시작한다. 세션 저장(Redis)이 실패하면 예외가 트랜잭션 밖으로 나가
		//    기업 · 회원 저장이 함께 취소된다(503 응답 뒤 DB 에 가입 정보가 남지 않는다)
		LoginSession session = loginSessionService.start(saved);
		// 9) 저장된 회원과 새 세션을 함께 돌려준다
		return new SignupResult(saved, session);
	}
}
