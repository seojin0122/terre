package kr.terre.renewal.docai;

import kr.terre.renewal.docai.DocAnalysisRepository.Candidate;
import kr.terre.renewal.docai.DocAnalysisRepository.Page;
import kr.terre.renewal.docai.DocAnalysisRepository.Run;
import kr.terre.renewal.docai.DocAnalysisRepository.Unit;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;

/** AI 문서 분석 응답 모양. 화면이 쓰는 값만 담고 서버 경로 · 원문 파일 위치는 넣지 않는다 */
public final class DocAnalysisViews {

    private DocAnalysisViews() {
    }

    /**
     * 작업 요약(왼쪽 메뉴 '작업' · 홈 카드 · 문서 목록).
     *
     * @param pagesDone  AI 가 끝낸 쪽(읽지 못한 쪽 포함)
     * @param needCheck  시스템이 찾은 확인 필요 후보(글자 인식과 다르게 읽음 · 글자 인식 실패)
     * @param imageOnly  그림에서 읽고 아직 글자 대조 전인 후보
     */
    public record Brief(long id, long materialId, long fileId, long siteId, String siteName, String fileName, String framework, String status,
                        String phase, Integer pageCount, Integer pagesScan, int pagesDone, int pagesFailed, int candidates,
                        int needCheck, int imageOnly, int ocrPending, String createdAt, String startedAt, String finishedAt,
                        boolean seen, String errorCode, String title) {
    }

    public record PageView(int page, String kind, String ai, String ocr, String errorCode) {
    }

    public record UnitView(int seq, int firstPage, int lastPage, String status, String errorCode, int attempts, Integer ms, String finishedAt) {
    }

    public record CandidateView(int ordinal, long indicatorId, int page, String quote, String reason, String valueText,
                                String statementKind, String period, String scope, JsonNode measurements, JsonNode ranges,
                                String source, String checkState, JsonNode regions, String ocrReading, JsonNode reviewNotes,
                                boolean dismissed, String approvedAt) {
    }

    public record Usage(int calls, long inputTokens, long outputTokens) {
    }

    public record Detail(Brief brief, JsonNode indicators, List<PageView> pages, List<UnitView> units,
                         List<CandidateView> candidates, Usage usage, int attempts, String analyzerVersion, JsonNode imageBlocks) {
    }

    /** 목록용: 미리 센 개수로(후보 원문을 읽지 않는다) */
    static Brief brief(Run r, DocAnalysisRepository.Counts n) {
        return new Brief(r.id(), r.materialId(), r.fileId(), r.siteId(), r.siteName(), r.fileName(), r.framework(), r.status(), r.phase(),
                r.pageCount(), r.pagesScan(), n.done(), n.failed(), n.live(), n.check(), n.image(), n.ocrPending(), r.createdAt(),
                r.startedAt(), r.finishedAt(), r.seenAt() != null, r.errorCode(), titleOf(r));
    }

    static Brief brief(Run r, List<Page> pages, List<Candidate> cands, int ocrPending) {
        int done = (int) pages.stream().filter(p -> !"WAIT".equals(p.aiState())).count();
        int failed = (int) pages.stream().filter(p -> "FAILED".equals(p.aiState())).count();
        List<Candidate> live = cands.stream().filter(c -> c.dismissedAt() == null).toList();
        int check = (int) live.stream().filter(DocAnalysisViews::needsCheck).count();
        int image = (int) live.stream().filter(c -> "IMAGE_ONLY".equals(c.checkState())).count();
        return new Brief(r.id(), r.materialId(), r.fileId(), r.siteId(), r.siteName(), r.fileName(), r.framework(), r.status(), r.phase(),
                r.pageCount(), r.pagesScan(), done, failed, live.size(), check, image, ocrPending, r.createdAt(), r.startedAt(),
                r.finishedAt(), r.seenAt() != null, r.errorCode(), titleOf(r));
    }

    /** 화면에 보일 문서 이름: 일반 문서는 제목, 제목이 없으면 원본 파일 이름 */
    static String titleOf(Run r) {
        return r.title() == null || r.title().isBlank() ? r.fileName() : r.title();
    }

    /** 시스템이 찾은 확인 필요(글자 인식과 다르게 읽음 · 글자 인식 실패). AI 가 단 메모는 카드에만 보이고 세지 않는다 */
    static boolean needsCheck(Candidate c) {
        return "OCR_MISMATCH".equals(c.checkState()) || "OCR_FAILED".equals(c.checkState());
    }

    static Detail detail(Run r, List<Page> pages, List<Unit> units, List<Candidate> cands, int ocrPending, JsonNode imageBlocks, ObjectMapper json) {
        return new Detail(brief(r, pages, cands, ocrPending), json.readTree(r.indicatorDefs()),
                pages.stream().map(p -> new PageView(p.page(), p.kind(), p.aiState(), p.ocrState(), p.errorCode())).toList(),
                units.stream().map(u -> new UnitView(u.seq(), u.firstPage(), u.lastPage(), u.status(), u.errorCode(), u.attempts(), u.ms(), u.finishedAt())).toList(),
                cands.stream().map(c -> new CandidateView(c.ordinal(), c.indicatorId(), c.page(), c.quote(), c.reason(), c.valueText(),
                        c.statementKind(), c.period(), c.scope(), json.readTree(c.measurements()), json.readTree(c.ranges()), c.source(),
                        c.checkState(), json.readTree(c.regions()), c.ocrReading(), json.readTree(c.reviewNotes()), c.dismissedAt() != null, c.approvedAt())).toList(),
                new Usage(r.calls(), r.inputTokens(), r.outputTokens()), r.attempts(), r.analyzerVersion(), imageBlocks);
    }
}
