package kr.terre.domain.member.infrastructure;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import kr.terre.domain.member.model.RefreshLookup;
import kr.terre.domain.member.model.TokenStore;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 로그인 토큰 저장소 포트의 Redis 구현(어댑터). 변환과 저장만 하고 업무 규칙은 두지 않는다.
 *
 * <p>Redis 에 만드는 키 :
 * <ul>
 *   <li>{@code access:{jti}} — 허용 목록. 있어야 액세스 토큰을 통과시킨다 (값: 회원 번호)</li>
 *   <li>{@code refresh:{해시}} — 아직 쓰지 않은 리프레시 토큰 (값: {@code 회원번호:액세스jti}, 옛 값은 회원 번호만)</li>
 *   <li>{@code refresh-used:{해시}} — 이미 쓴 리프레시 토큰 표시, 다시 오면 재사용으로 본다 (값: refresh 와 같은 형식)</li>
 *   <li>{@code member-access:{회원}} · {@code member-refresh:{회원}} — 회원별 토큰 목록. 전부 폐기할 때 쓴다</li>
 * </ul>
 */
@Component
@RequiredArgsConstructor
class TokenStoreAdapter implements TokenStore {

	// 리프레시 값에서 회원 번호와 액세스 jti 를 나누는 글자
	private static final String SEPARATOR = ":";
	private static final String ACCESS = "access:";
	private static final String REFRESH = "refresh:";
	private static final String REFRESH_USED = "refresh-used:";
	private static final String MEMBER_ACCESS = "member-access:";
	private static final String MEMBER_REFRESH = "member-refresh:";

	private final StringRedisTemplate redis;

	@Override
	public void saveAccess(String jti, long memberId, Duration ttl) {
		// 허용 목록에 넣고 유효시간이 지나면 저절로 사라지게 한다
		redis.opsForValue().set(ACCESS + jti, String.valueOf(memberId), ttl);
		// 회원별 목록에도 적어 둔다. 목록 자체도 같은 유효시간 뒤에 사라진다
		addToMemberSet(MEMBER_ACCESS + memberId, jti, ttl);
	}

	@Override
	public boolean isAccessActive(String jti) {
		return Boolean.TRUE.equals(redis.hasKey(ACCESS + jti));
	}

	@Override
	public void revokeAccess(String jti) {
		redis.delete(ACCESS + jti);
	}

	@Override
	public void saveRefresh(String tokenHash, long memberId, String accessJti, Duration ttl) {
		// 값을 "회원번호:액세스jti" 로 저장한다. 예: "12:82702b50-..." (재발급 때 이전 액세스를 폐기하려고 jti 도 함께 둔다)
		redis.opsForValue().set(REFRESH + tokenHash, memberId + SEPARATOR + accessJti, ttl);
		addToMemberSet(MEMBER_REFRESH + memberId, tokenHash, ttl);
	}

	@Override
	public RefreshLookup consumeRefresh(String tokenHash) {
		String refreshKey = REFRESH + tokenHash;
		// 1) 지우기 전에 남은 유효시간(밀리초)을 읽어 둔다. 사용됨 표시를 같은 시간 동안만 두려는 것이다
		Long remainingMs = redis.getExpire(refreshKey, TimeUnit.MILLISECONDS);
		// 2) 읽으면서 동시에 지운다(GETDEL, Redis 6.2+). 한 명령이라 동시에 온 요청 중 한 쪽만 값을 받는다
		String value = redis.opsForValue().getAndDelete(refreshKey);
		if (value != null) {
			// 3) 이긴 요청: 사용됨 표시를 같은 형식의 값으로 남긴다. 남은 시간이 없으면(곧 만료) 표시 없이 넘어간다
			if (remainingMs != null && remainingMs > 0) {
				redis.opsForValue().set(REFRESH_USED + tokenHash, value, Duration.ofMillis(remainingMs));
			}
			// 4) "회원번호:jti" 를 나눠 VALID 결과에 담는다
			return toLookup(value, true);
		}
		// 5) 지울 게 없었다: 이미 쓴 토큰이 다시 온 것인지, 아예 모르는 토큰인지 사용됨 표시로 가른다
		String used = redis.opsForValue().get(REFRESH_USED + tokenHash);
		return used != null ? toLookup(used, false) : RefreshLookup.unknown();
	}

	/** "회원번호:jti" 값을 첫 ':' 에서 나눠 결과로 바꾼다. ':' 이 없는 옛 값("12")이면 jti 는 null 이다. */
	private static RefreshLookup toLookup(String value, boolean valid) {
		// 첫 ':' 위치. jti 는 UUID 라 ':' 가 없다. 없으면 -1
		int idx = value.indexOf(SEPARATOR);
		// 회원 번호 부분: ':' 이 있으면 앞쪽, 없으면 전체
		long memberId = Long.parseLong(idx < 0 ? value : value.substring(0, idx));
		// jti 부분: ':' 이 있고 뒤에 글자가 있을 때만, 아니면 null
		String accessJti = idx < 0 || idx == value.length() - 1 ? null : value.substring(idx + 1);
		return valid ? RefreshLookup.valid(memberId, accessJti) : RefreshLookup.reused(memberId, accessJti);
	}

	@Override
	public void revokeAll(long memberId) {
		deleteAllInSet(MEMBER_ACCESS + memberId, ACCESS);
		deleteAllInSet(MEMBER_REFRESH + memberId, REFRESH);
	}

	/** 회원별 목록에 값을 넣고, 목록이 이번 토큰보다 먼저 사라지지 않게 유효시간을 다시 맞춘다. */
	private void addToMemberSet(String setKey, String value, Duration ttl) {
		redis.opsForSet().add(setKey, value);
		redis.expire(setKey, ttl);
	}

	/** 목록에 적힌 토큰 키를 모두 지우고 목록도 지운다. */
	private void deleteAllInSet(String setKey, String tokenKeyPrefix) {
		Set<String> members = redis.opsForSet().members(setKey);
		if (members != null && !members.isEmpty()) {
			redis.delete(members.stream().map(v -> tokenKeyPrefix + v).collect(Collectors.toList()));
		}
		redis.delete(setKey);
	}
}
