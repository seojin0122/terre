package kr.terre.domain.report.presentation;

import java.util.List;
import kr.terre.domain.report.application.ReportCrosswalkService;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.actor.CurrentActor;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/report")
@RequiredArgsConstructor
public class ReportCrosswalkController {
    private final ReportCrosswalkService service;
    public record Link(long indicatorId, String framework, String code, String name, String disclosureCode,
            String rule, String inputType, boolean siteScoped, String status) {}
    public record Row(long indicatorId, String framework, String code, String name, String disclosureCode,
            String rule, String inputType, boolean siteScoped, String status, String crosswalk,
            List<Link> links, List<String> unresolved, boolean hasInput) {
        static Row from(ReportCrosswalkService.Row r) {
            return new Row(r.indicatorId(), r.framework(), r.code(), r.name(), r.disclosureCode(), r.rule(), r.inputType(),
                    r.siteScoped(), r.status(), r.crosswalk(), r.links().stream().map(l -> new Link(l.indicatorId(), l.framework(),
                    l.code(), l.name(), l.disclosureCode(), l.rule(), l.inputType(), l.siteScoped(), l.status())).toList(), r.unresolved(), r.hasInput());
        }
    }
    public record ReuseRequest(List<Long> targetIds) {}
    public record Reuse(long indicatorId, String code, boolean ok, String message) {}
    @GetMapping("/crosswalk")
    public List<Row> table(@CurrentActor Actor actor, @RequestParam(required = false) Long org) {
        return service.table(actor, org).stream().map(Row::from).toList();
    }
    @PostMapping("/items/{id}/reuse")
    public List<Reuse> reuse(@CurrentActor Actor actor, @PathVariable long id, @RequestBody ReuseRequest request,
            @RequestParam(required = false) Long org) {
        return service.reuse(actor, id, request.targetIds(), org).stream()
                .map(r -> new Reuse(r.indicatorId(), r.code(), r.ok(), r.message())).toList();
    }
}
