package kr.terre.renewal.material;
import kr.terre.renewal.security.CurrentUser;
import kr.terre.domain.evidence.application.PdfAnalysisService;
import kr.terre.domain.evidence.presentation.PdfAnalysisResponse;
import org.springframework.web.bind.annotation.*;
import java.util.List;
/** Existing native files and AI history stay available without running the model again. */
@RestController
@RequestMapping("/api/v1/renewal/legacy")
public class LegacyDocumentController {
 private final CurrentUser current; private final LegacyMaterialBridge bridge; private final PdfAnalysisService analyses;
 public LegacyDocumentController(CurrentUser current,LegacyMaterialBridge bridge,PdfAnalysisService analyses){this.current=current;this.bridge=bridge;this.analyses=analyses;}
 @GetMapping("/uploads") public List<LegacyMaterialBridge.LegacyUpload> list(){return bridge.uploads(current.actor());}
 @GetMapping("/uploads/{id}/analyses") public List<PdfAnalysisResponse> history(@PathVariable long id){return analyses.list(current.actor().toNative(),id).stream().map(PdfAnalysisResponse::from).toList();}
 @GetMapping("/analyses/{id}") public PdfAnalysisResponse detail(@PathVariable long id){return PdfAnalysisResponse.from(analyses.read(current.actor().toNative(),id));}
}
