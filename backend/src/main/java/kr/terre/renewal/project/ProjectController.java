package kr.terre.renewal.project;

import java.util.List;
import kr.terre.domain.project.application.ProjectService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController("renewalProjectProjectController")
@RequestMapping("/api/v1/renewal/projects")
@RequiredArgsConstructor
public class ProjectController {
    private final ProjectService projects;

    @GetMapping
    public List<ProjectResponse> list(@CurrentActor Actor actor) {
        return projects.list(actor).stream().map(ProjectResponse::from).toList();
    }

    @GetMapping("/customers")
    public List<ProjectCustomerResponse> customers(@CurrentActor Actor actor) {
        return projects.customers(actor).stream().map(ProjectCustomerResponse::from).toList();
    }

    @PostMapping
    public ResponseEntity<ProjectResponse> create(@CurrentActor Actor actor, @RequestBody ProjectRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ProjectResponse.from(projects.create(actor, request.toCommand())));
    }
}
