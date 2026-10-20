package kr.terre.domain.member.presentation;

import kr.terre.domain.member.model.MyProfile;

/** GET /me, POST /auth/login 응답. frontend/src/lib/api.ts 의 Me 와 같다. */
public record MeResponse(long id, String email, String name, String role, OrgRefResponse org, boolean onboarded) {

	public record OrgRefResponse(long id, String name) {
	}

	public static MeResponse from(MyProfile profile) {
		OrgRefResponse org = profile.org() == null
				? null
				: new OrgRefResponse(profile.org().id(), profile.org().name());
		return new MeResponse(profile.id(), profile.email(), profile.name(), profile.role().name(), org,
				profile.onboarded());
	}
}
