package kr.terre.domain.reference.model;

import java.util.List;

/** 현재 참고자료 출처 조회 포트. 과거 진단이 사용한 자료의 판본을 복원하는 용도로 쓰지 않는다. */
public interface DataSourceRepository {
    /** 전체 출처를 sort 오름차순, 같은 순서에서는 code 오름차순으로 읽는다. */
    List<DataSourceReference> findAllOrdered();
}
