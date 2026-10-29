package kr.terre.domain.project.model;

import java.util.List;

/** 프로젝트 저장과 고객·대상지·관측 집계를 읽는 포트. */
public interface ProjectRepository {
    List<Project> findActiveProjects();
    List<ProjectCustomer> findActiveCustomers();
    boolean lockActiveCustomer(long orgId);
    boolean isEmd(String code);
    Project create(long orgId, String regionCode, StartMonth startMonth, long createdBy);
}
