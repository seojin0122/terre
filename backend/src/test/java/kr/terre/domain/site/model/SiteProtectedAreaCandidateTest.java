package kr.terre.domain.site.model;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 내부 판정과 대표점 거리 기반 반경 집계를 섞지 않는 보호지역 후보 계약이다. */
class SiteProtectedAreaCandidateTest {

    @Test
    void 부지_경계가_교차해도_대표점이_반경_밖이면_내부와_반경_집계를_구분한다() {
        // 준비(Given): 습지 지정 22번은 대표점에서 7000 m 떨어져 있다.
        SiteProtectedAreaCandidate area = new SiteProtectedAreaCandidate(22L, "WETLAND", 7000.0,
                false, true);

        // 실행(When): 대표점은 밖이지만 사업장 부지가 습지와 교차하는 후보를 판정한다.
        // 검증(Then): 부지 경계 교차만으로도 사업장은 해당 지정의 내부에 걸친다.
        assertThat(area.inside()).isTrue();
        // 검증(Then): 내부 표시 때문에 대표점 거리 7000 m를 0으로 바꾸면 안 된다.
        assertThat(area.distanceM()).isEqualTo(7000.0);
        // 검증(Then): 5000 m 원의 집계는 대표점 거리로 판단하므로 이 지정은 반경 밖이다.
        assertThat(area.inRadius(5000)).isFalse();
        // 검증(Then): 습지는 참고 버퍼가 아닌 실제 지정 보호지역이다.
        assertThat(area.designated()).isTrue();
    }

    @Test
    void 대표점이_지정_안이면_내부이고_대표점_반경에도_들어간다() {
        // 준비(Given): 대표점 자체가 습지 안에 있어 거리가 0 m이고 부지 교차 결과는 없다.
        SiteProtectedAreaCandidate area = new SiteProtectedAreaCandidate(23L, "WETLAND", 0.0,
                true, false);

        // 실행(When): 대표점과 부지 교차 결과를 따로 가진 후보를 판정한다.
        // 검증(Then): 대표점이 안에 있으므로 내부로 표시한다.
        assertThat(area.inside()).isTrue();
        // 검증(Then): 실제 대표점 거리 0 m를 유지한다.
        assertThat(area.distanceM()).isZero();
        // 검증(Then): 대표점 거리 0 m는 5000 m 원 안이다.
        assertThat(area.inRadius(5000)).isTrue();
    }

    @Test
    void 국립공원_3km_참고_버퍼는_반경에_있어도_지정_보호지역이_아니다() {
        // 준비(Given): 국립공원 참고 버퍼는 대표점에서 1000 m로 가까운 별도 레이어다.
        SiteProtectedAreaCandidate buffer = new SiteProtectedAreaCandidate(24L, "NATIONAL_PARK_3KM", 1000.0,
                false, false);

        // 실행(When): 5000 m 원 안의 후보라도 실제 지정 여부를 별도로 확인한다.
        // 검증(Then): 참고 버퍼는 원 안에 있을 수 있으므로 반경 결과 자체는 참이다.
        assertThat(buffer.inRadius(5000)).isTrue();
        // 검증(Then): 참고 버퍼는 실제 지정 건수에 넣지 않도록 designated가 거짓이다.
        assertThat(buffer.designated()).isFalse();
    }
}