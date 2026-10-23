package kr.terre.domain.site.model;

import java.util.List;

/**
 * 사업장 영역. 하나 이상의 폴리곤으로 이루어진다.
 * 폴리곤 = 고리 목록(첫 고리가 바깥 경계, 나머지는 구멍), 고리 = 위치 목록(처음과 끝이 같아 닫혀 있다).
 */
public record SiteBoundary(List<List<List<Position>>> polygons) {
}
