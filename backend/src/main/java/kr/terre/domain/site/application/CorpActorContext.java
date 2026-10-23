package kr.terre.domain.site.application;

import kr.terre.domain.site.model.SiteActor;

/** 같은 스레드(요청 하나)에서 권한 확인을 마친 현재 회원을 담아 두는 저장소. */
public final class CorpActorContext {

	private CorpActorContext() {
	}

	/** 현재 회원을 꺼낸다. 담긴 회원이 없으면 IllegalStateException 을 던지는 것이 의도다. */
	public static SiteActor current() {
		// 뼈대: 아직 구현하지 않았다.
		throw new UnsupportedOperationException();
	}

	/** 현재 회원을 담는다(같은 패키지의 아스펙트만 사용). */
	static void set(SiteActor actor) {
		// 뼈대: 아직 구현하지 않았다.
		throw new UnsupportedOperationException();
	}

	/** 담아 둔 회원을 비운다(실행이 끝나면 반드시 호출). */
	static void clear() {
		// 뼈대: 아직 구현하지 않았다.
		throw new UnsupportedOperationException();
	}
}
