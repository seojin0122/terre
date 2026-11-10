"""AI 문서 분석(사업장 문서에서 공시 근거 후보 찾기). 서버(Spring)가 단위마다 부르는 내부 기능이다.

- inspect: 파일 검사와 쪽 목록(글자 쪽 / 스캔 쪽, 미적용 가림)
- render: 쪽 그림(JPEG)
- gms: GMS Responses API 호출(https, 리다이렉트 없음, store:false, 응답 크기 제한)
- locate: 글자 쪽에서 인용문의 위치 박스
"""
