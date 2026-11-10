package kr.terre.renewal.report;

import java.nio.charset.StandardCharsets;
import java.util.List;
import kr.terre.renewal.report.dto.*;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;

@RestController("renewalReportExportController")
@RequestMapping("/api/v1/renewal/reports/exports")
public class ExportController {
    private final CurrentUser current; private final ExportService exports;
    public ExportController(CurrentUser current,ExportService exports){this.current=current;this.exports=exports;}
    @PostMapping public ResponseEntity<ExportStatus> create(@RequestBody ExportRequest req,@RequestParam(required=false) Long orgId){
        return ResponseEntity.accepted().body(exports.create(current.actor(),req,orgId));
    }
    @GetMapping public List<ExportRow> list(@RequestParam(required=false) Long orgId){return exports.list(current.actor(),orgId);}
    @GetMapping("/{id}") public ExportStatus status(@PathVariable long id){return exports.status(current.actor(),id);}
    @GetMapping("/{id}/file") public ResponseEntity<byte[]> file(@PathVariable long id){
        var f=exports.file(current.actor(),id);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(f.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(f.fileName(),StandardCharsets.UTF_8).build().toString())
                .body(f.content());
    }
}
