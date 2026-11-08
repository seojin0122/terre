# 회원(계정) (member)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 6 |
| application | 9 |
| model | 12 |
| infrastructure | 11 |
| **합계** | **38** |

## 도메인 모델

`model` 패키지가 이 도메인의 업무 그 자체다. 값·상태·규칙과 바깥을 부르는 포트가 여기 있다.
Spring · JPA · HTTP 를 모르는 순수 Java 다.

```mermaid
classDiagram
  direction LR
  class CredentialsAuthenticator {
    <<port>>
    +authenticate() Optional~Member~
  }
  class DuplicateEmailException {
    <<exception>>
  }
  class Member {
    <<value>>
    +Long id
    +Long orgId
    +String email
    +String passwordHash
    +String name
    +MemberRole role
    +MemberStatus status
    +boolean onboarded
    +String department
    +UserType userType
    +canLogin() boolean
    +canOnboard() boolean
    +skipOnboarding() Member
    +completeOnboarding() Member
  }
  class MemberRepository {
    <<port>>
    +findByEmail() Optional~Member~
    +findById() Optional~Member~
    +findByIdForUpdate() Optional~Member~
    +existsByRole() boolean
    +save() Member
  }
  class MemberStatus {
    <<enum>>
    ACTIVE
    DISABLED
  }
  class MyProfile {
    <<value>>
    +long id
    +String email
    +String name
    +MemberRole role
    +OrgRef org
    +boolean onboarded
  }
  class OrgRef {
    <<value>>
    +long id
    +String name
  }
  class Outcome {
    <<enum>>
    VALID
    REUSED
  }
  class PasswordHasher {
    <<port>>
    +matches() boolean
    +hash() String
  }
  class RefreshLookup {
    <<value>>
    +Outcome outcome
    +Long memberId
    +String accessJti
    +valid() RefreshLookup
    +reused() RefreshLookup
    +unknown() RefreshLookup
  }
  class TokenStore {
    <<port>>
    +saveAccess() void
    +isAccessActive() boolean
    +revokeAccess() void
    +saveRefresh() void
    +consumeRefresh() RefreshLookup
    +revokeAll() void
  }
  class UserType {
    <<enum>>
    ESG
    ENV
    PLANNING
    OTHER
  }
  class 는 {
    <<value>>
    +completeOnboarding() Member
  }
  Member --> MemberStatus
  Member --> UserType
  MyProfile --> OrgRef
  RefreshLookup --> Outcome
```

## 계층 배선

어느 컨트롤러가 어느 서비스를 부르고, 어느 어댑터가 어느 포트를 구현하는지.

```mermaid
classDiagram
  direction LR
  class AuthController {
    <<presentation>>
  }
  class MeController {
    <<presentation>>
  }
  class LoginService {
    <<application>>
  }
  class LoginSessionService {
    <<application>>
  }
  class MeService {
    <<application>>
  }
  class OnboardingService {
    <<application>>
  }
  class SignupService {
    <<application>>
  }
  class CredentialsAuthenticator {
    <<port>>
  }
  class MemberRepository {
    <<port>>
  }
  class MemberStatus {
    <<enum>>
  }
  class PasswordHasher {
    <<port>>
  }
  class TokenStore {
    <<port>>
  }
  class UserType {
    <<enum>>
  }
  class AccessTokenActiveValidator {
    <<infrastructure>>
  }
  class BcryptPasswordHasher {
    <<infrastructure>>
  }
  class MemberJwtAuthenticationConverter {
    <<infrastructure>>
  }
  class MemberPrincipal {
    <<infrastructure>>
  }
  class MemberRepositoryAdapter {
    <<infrastructure>>
  }
  class MemberUserDetailsService {
    <<infrastructure>>
  }
  class SpringCredentialsAuthenticator {
    <<infrastructure>>
  }
  class TokenStoreAdapter {
    <<infrastructure>>
  }
  BcryptPasswordHasher ..|> PasswordHasher
  MemberRepositoryAdapter ..|> MemberRepository
  SpringCredentialsAuthenticator ..|> CredentialsAuthenticator
  TokenStoreAdapter ..|> TokenStore
  LoginService --> CredentialsAuthenticator
  LoginSessionService --> TokenStore
  LoginSessionService --> MemberRepository
  MeService --> MemberRepository
  OnboardingService --> MemberRepository
  SignupService --> MemberRepository
  SignupService --> PasswordHasher
  SignupService --> LoginSessionService
  AccessTokenActiveValidator --> TokenStore
  MemberJwtAuthenticationConverter --> MemberRepository
  MemberUserDetailsService --> MemberRepository
  AuthController --> LoginService
  AuthController --> LoginSessionService
  AuthController --> MeService
  AuthController --> SignupService
  MeController --> MeService
  MeController --> OnboardingService
```

## 다른 도메인과의 연결

이 도메인이 쓰는 것:

- `disclosure` 의 `application` (1곳)
- `organization` 의 `application` (1곳)
- `organization` 의 `model` (1곳)  ⚠️ **규칙 위반 — 다른 도메인은 `application` 으로만 부른다**

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
