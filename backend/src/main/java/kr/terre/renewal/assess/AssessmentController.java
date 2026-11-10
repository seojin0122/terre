package kr.terre.renewal.assess;

import java.util.*;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController("renewalAssessAssessmentController")
@RequestMapping("/api/v1/renewal")
public class AssessmentController {
    private final CurrentUser current;private final AssessmentResultService results;
    public AssessmentController(CurrentUser current,AssessmentResultService results){this.current=current;this.results=results;}
    @PostMapping("/sites/{siteId}/assessments") public ResponseEntity<Map<String,Object>> run(@PathVariable long siteId){return ResponseEntity.status(201).body(results.diagnose(siteId,current.actor()));}
    @GetMapping("/sites/{siteId}/assessments/latest") public ResponseEntity<Map<String,Object>> latest(@PathVariable long siteId){return results.latest(siteId,current.actor()).map(ResponseEntity::ok).orElseGet(()->ResponseEntity.noContent().build());}
    @GetMapping("/sites/{siteId}/assessments") public List<Map<String,Object>> history(@PathVariable long siteId){return results.history(siteId,current.actor());}
    @GetMapping("/assessments/{id}") public Map<String,Object> get(@PathVariable long id){return results.get(id,current.actor());}
}
