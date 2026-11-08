# 보호지역 (protectedarea)

`model` 이 비어 있다. 적재한 자료를 담는 JPA 엔티티만 있고,
읽기는 다른 도메인이 자기 저장소에서 직접 한다.

## 계층별 파일 수

| 계층 | 파일 |
| --- | --- |
| presentation | 1 |
| application | 1 |
| model | 1 |
| infrastructure | 7 |
| **합계** | **10** |

## 도메인 모델

그릴 모델이 없다.

## 다른 도메인과의 연결

다른 도메인과 직접 연결이 없다.

---

계층 규칙과 전체 의존관계는 [백엔드 README](../../../../../../../README.md)를 본다.
이 문서는 `python scripts/gen_backend_docs.py` 가 만든다. 손으로 고치지 않는다.
