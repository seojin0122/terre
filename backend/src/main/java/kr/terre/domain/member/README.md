# 회원(계정) (member)

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 6 |
| application | 9 |
| model | 12 |
| infrastructure | 11 |
| **합계** | **38** |

## 클래스 다이어그램

주요 타입만 그린다 — DTO(record) · JPA 엔티티 · 복합키는 개수가 많고 구조를 설명하지 않아 뺐다.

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
