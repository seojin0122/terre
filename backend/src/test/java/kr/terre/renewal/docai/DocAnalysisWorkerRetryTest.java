package kr.terre.renewal.docai;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.Optional;
import java.util.UUID;
import kr.terre.renewal.RenewalProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

/** No network/store/model calls. Real worker dispatch, repository and OCR boundaries are replaced. */
class DocAnalysisWorkerRetryTest {
    final DocAnalysisRepository repo = mock(DocAnalysisRepository.class);
    final DocScreeningClient screening = mock(DocScreeningClient.class);
    final DocOcrService ocr = mock(DocOcrService.class);
    final ObjectMapper json = new ObjectMapper();
    final RenewalProperties props = new RenewalProperties("unused", "http://127.0.0.1:1", "unused", true, "");
    final DocAnalysisWorker worker = new DocAnalysisWorker(repo, screening, ocr, props, json);

    @BeforeEach void claimedInspection() {
        when(repo.claim(any(UUID.class), eq(900))).thenReturn(Optional.of(1L));
        when(repo.run(1)).thenReturn(Optional.of(run()));
        when(repo.staleOcrPage()).thenReturn(Optional.empty());
        when(screening.relative("opaque.pdf")).thenReturn("opaque.pdf");
    }

    @Test void inspectionTimeoutDefersInsteadOfImmediatelyReleasingAndOcrStillGetsATurn() {
        when(screening.inspect(anyString(), anyString())).thenThrow(new DocScreeningClient.ScreeningFailure(504, "ANALYSIS_TIMEOUT"));
        worker.tick();
        verify(repo).deferFailure(eq(1L), any(UUID.class), eq("ANALYSIS_TIMEOUT"));
        verify(repo, never()).release(anyLong(), any());
        verify(repo, never()).fail(anyLong(), any(), anyString(), anyString());
        verify(ocr).runNext();
        verify(repo).staleOcrPage();
    }

    @Test void permanentFileFailureIsTerminalAndDoesNotEnterAutomaticBackoff() {
        when(screening.inspect(anyString(), anyString())).thenThrow(new DocScreeningClient.ScreeningFailure(400, "INVALID_PDF"));
        worker.tick();
        verify(repo).fail(eq(1L), any(UUID.class), eq("INVALID_FILE"), eq("INVALID_PDF"));
        verify(repo, never()).deferFailure(anyLong(), any(), anyString());
        verify(ocr).runNext();
    }

    @Test void missingConfigurationIsTerminalRatherThanRetryingForeverDuringInspection() {
        when(screening.inspect(anyString(), anyString())).thenThrow(new DocScreeningClient.ScreeningFailure(503, "ANALYZER_NOT_CONFIGURED"));
        worker.tick();
        verify(repo).fail(eq(1L), any(UUID.class), eq("FAILED"), eq("ANALYZER_NOT_CONFIGURED"));
        verify(repo, never()).deferFailure(anyLong(), any(), anyString());
    }

    @Test void unexpectedWorkerErrorAlsoHasBoundedBackoffAndDoesNotBlockOcr() {
        when(screening.inspect(anyString(), anyString())).thenThrow(new IllegalStateException("synthetic worker failure"));
        worker.tick();
        verify(repo).deferFailure(eq(1L), any(UUID.class), eq("WORKER_ERROR"));
        verify(ocr).runNext();
        verify(repo).staleOcrPage();
    }

    @Test void successfulInspectionUsesItsCheckpointAndReleasesOnlyAfterSaving() {
        when(screening.inspect(anyString(), anyString())).thenReturn(json.readTree("{\"pageCount\":1,\"pages\":[{\"page\":1,\"kind\":\"TEXT\"}]}"));
        when(repo.holds(eq(1L), any(UUID.class))).thenReturn(true);
        when(repo.saveInspection(eq(1L), any(UUID.class), eq(1), eq(1), eq(0), anyList(), anyList())).thenReturn(true);
        worker.tick();
        var order = inOrder(repo);
        order.verify(repo).saveInspection(eq(1L), any(UUID.class), eq(1), eq(1), eq(0), anyList(), anyList());
        order.verify(repo).release(eq(1L), any(UUID.class));
        verify(repo, never()).deferFailure(anyLong(), any(), anyString());
        verify(ocr).runNext();
    }

    @Test void inspectionWhoseLeaseWasLostCannotSaveOrReleaseTheNewOwner() {
        when(screening.inspect(anyString(), anyString())).thenReturn(json.readTree("{\"pageCount\":1,\"pages\":[]}"));
        when(repo.holds(eq(1L), any(UUID.class))).thenReturn(false);
        worker.tick();
        verify(repo, never()).saveInspection(anyLong(), any(), anyInt(), anyInt(), anyInt(), anyList(), anyList());
        verify(repo, never()).release(anyLong(), any());
        verify(ocr).runNext();
    }

    @Test void ocrFailureDoesNotSkipLaterOcrResultReconciliation() {
        when(repo.claim(any(UUID.class), eq(900))).thenReturn(Optional.empty());
        doThrow(new IllegalStateException("synthetic OCR failure")).when(ocr).runNext();
        when(repo.staleOcrPage()).thenReturn(Optional.of(new long[]{7, 2}));
        worker.tick();
        verify(ocr).apply(7, 2);
    }

    @Test void disabledAnalysisDoesNotClaimOrProcessAnyQueue() {
        var disabled = new RenewalProperties("unused", "http://127.0.0.1:1", "unused", false, "");
        new DocAnalysisWorker(repo, screening, ocr, disabled, json).tick();
        verifyNoInteractions(repo, screening, ocr);
    }

    private static DocAnalysisRepository.Run run() {
        return new DocAnalysisRepository.Run(1, 100, 1, 1, 1, "a".repeat(64), "TNFD", "[]", "test", "RUNNING", "INSPECT",
                null, null, null, null, 1, 0, 0, 0, "created", null, null, null,
                "synthetic.pdf", "synthetic site", "DOCUMENT", "opaque.pdf", "synthetic title", false, 1, 1L, false, null);
    }
}
