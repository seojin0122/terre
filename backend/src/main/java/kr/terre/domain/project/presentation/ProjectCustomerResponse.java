package kr.terre.domain.project.presentation;

import kr.terre.domain.project.model.ProjectCustomer;

public record ProjectCustomerResponse(long id, String name) {
    static ProjectCustomerResponse from(ProjectCustomer customer) {
        return new ProjectCustomerResponse(customer.id(), customer.name());
    }
}
