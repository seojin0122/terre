package kr.terre.renewal.docai;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import kr.terre.renewal.RenewalProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** Image OCR is a prerequisite to evidence analysis; no model/store/network is used here. */
class DocImageAnalysisWorkerTest {
    final DocAnalysisRepository repo = mock(DocAnalysisRepository.class);
    final DocScreeningClient screening = mock(DocScreeningClient.class);
    final DocOcrService ocr = mock(DocOcrService.class);
    final ObjectMapper json = new ObjectMapper();
    final RenewalProperties props = new RenewalProperties("unused", "http://127.0.0.1:1", "unused", true, "");
    final DocAnalysisWorker worker = new DocAnalysisWorker(repo, screening, ocr, props, json);

    @BeforeEach void prepare() {
        when(repo.claim(any(UUID.class), eq(900))).thenReturn(Optional.of(1L));
        when(repo.sourceMime(1)).thenReturn("image/png");
        when(repo.run(1)).thenReturn(Optional.of(run("AI")));
        when(screening.relative("opaque.png")).thenReturn("opaque.png");
        when(repo.nextUnit(1)).thenReturn(Optional.of(new DocAnalysisRepository.Unit(0, 1, 1, "WAIT", null, 0, null, null, null)));
        when(repo.staleOcrPage()).thenReturn(Optional.empty());
        when(repo.holds(eq(1L), any(UUID.class))).thenReturn(true);
        when(repo.pages(1)).thenReturn(List.of(new DocAnalysisRepository.Page(1, "SCAN", 0, 1, "WAIT", "QUEUED", null)));
    }

    @Test void imageInspectionKeepsItsMimeAndEnqueuesOcrAfterCheckpoint() {
        when(repo.run(1)).thenReturn(Optional.of(run("INSPECT")));
        when(screening.inspect("opaque.png", "a".repeat(64), "image/png")).thenReturn(json.readTree("{\"pageCount\":1,\"pages\":[{\"page\":1,\"kind\":\"SCAN\"}]}"));
        when(repo.saveInspection(eq(1L), any(UUID.class), eq(1), eq(0), eq(1), anyList(), anyList())).thenReturn(true);
        worker.tick();
        var order = inOrder(repo);
        order.verify(repo).saveInspection(eq(1L), any(UUID.class), eq(1), eq(0), eq(1), anyList(), anyList());
        order.verify(repo).enqueueOcr(1, 1);
        order.verify(repo).release(eq(1L), any(UUID.class));
        verify(screening, never()).inspect(anyString(), anyString());
        verify(screening, never()).unit(anyMap());
    }

    @Test void waitingForOcrDoesNotCallGmsOrTreatImageAsEmptyEvidence() {
        when(repo.ocrResult(1, 1)).thenReturn(Optional.empty());
        worker.tick();
        verify(repo).enqueueOcr(1, 1);
        verify(repo).waitForOcr(eq(1L), any(UUID.class));
        verify(screening, never()).unit(anyMap());
        verify(repo, never()).finish(anyLong(), any(), anyString(), any());
        verify(ocr).runNext();
    }

    @Test void failedOcrIsRecordedAsFailureInsteadOfModelGuessOrNoEvidence() {
        when(repo.ocrResult(1, 1)).thenReturn(Optional.empty());
        when(repo.pages(1)).thenReturn(List.of(new DocAnalysisRepository.Page(1, "SCAN", 0, 1, "WAIT", "FAILED", null)));
        worker.tick();
        verify(repo).saveUnit(eq(1L), any(UUID.class), eq(0), eq("FAILED"), eq("OCR_FAILED"), isNull(), eq(0), eq(List.of()), eq(0), eq(0L), eq(0L), eq("FAILED"), eq("OCR_FAILED"));
        verify(screening, never()).unit(anyMap());
    }

    @Test void completedOcrIsPassedToAiAndCandidatesStillGoThroughOcrVerification() {
        var blocks = "[{\"text\":\"Board policy\",\"region\":[0.1,0.2,0.9,0.3],\"confidence\":0.98}]";
        when(repo.ocrResult(1, 1)).thenReturn(Optional.of(new DocAnalysisRepository.OcrResult(UUID.randomUUID(), blocks)));
        when(screening.unit(anyMap())).thenReturn(json.readTree("""
                {"status":"DONE","candidates":[{"indicatorId":9101,"page":1,"quote":"Board policy","valueText":"Board policy","source":"IMAGE","checkState":"IMAGE_ONLY","measurements":[],"ranges":[],"regions":[],"reviewNotes":[]}],"usage":{}}
                """));
        when(repo.saveUnit(eq(1L), any(UUID.class), eq(0), eq("DONE"), any(), any(), anyInt(), anyList(), anyInt(), anyLong(), anyLong(), eq("DONE"), any())).thenReturn(true);
        worker.tick();
        verify(screening).unit(argThat((Map<String, Object> body) -> "image/png".equals(body.get("mime"))
                && json.readTree(blocks).equals(body.get("ocrBlocks")) && "TNFD".equals(body.get("framework"))));
        verify(ocr).afterImageCandidates(1, 1);
        verify(repo).release(eq(1L), any(UUID.class));
        verify(repo, never()).markApproved(anyLong(), anyInt(), anyLong());
    }

    private static DocAnalysisRepository.Run run(String phase) {
        return new DocAnalysisRepository.Run(1, 100, 1, 1, 1, "a".repeat(64), "TNFD", "[]", "test:image-evidence-v2", "RUNNING", phase,
                1, 0, 1, null, 1, 0, 0, 0, "created", null, null, null,
                "synthetic.png", "synthetic site", "DOCUMENT", "opaque.png", "synthetic title", false, 1, 1000L, false, null);
    }
}
