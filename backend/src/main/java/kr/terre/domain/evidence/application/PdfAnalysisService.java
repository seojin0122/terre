package kr.terre.domain.evidence.application;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Collectors;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfAnalysisRepository;
import kr.terre.domain.evidence.model.PdfScreener;
import kr.terre.domain.evidence.model.UploadRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.storage.AttachmentStore;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 파일 권한과 현재 항목을 검사한 뒤 짧게 실행을 확보하고, DB 잠금 없이 분석한다. */
@Service
@RequiredArgsConstructor
public class PdfAnalysisService {
    private final UploadService uploads;
    private final AttachmentStore files;
    private final UploadRepository uploadRepository;
    private final IndicatorInputService indicators;
    private final PdfAnalysisRepository analyses;
    private final PdfScreener screener;
    private final SiteAccess sites;
    private final MaterialAccessService materials;

    public PdfAnalysis analyze(Actor actor, long uploadId, List<Long> ids) {
        return analyze(actor, uploadId, ids, false);
    }

    public PdfAnalysis analyze(Actor actor, long uploadId, List<Long> ids, boolean retry) {
        materials.checkAnalysis(actor, uploadId);
        // 사본은 분석이 끝날 때까지 쓴다. 닫아야 용량 정리가 치울 수 있다
        try (var file = uploads.download(actor, uploadId)) {
            return analyze(actor, uploadId, ids, retry, file);
        }
    }

    private PdfAnalysis analyze(Actor actor, long uploadId, List<Long> ids, boolean retry, UploadService.Download file) {
        var upload = uploadRepository.find(uploadId)
                .orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_NOT_FOUND));
        if (ids == null || ids.isEmpty() || ids.size() > 100 || ids.stream().anyMatch(i -> i == null || i <= 0)
                || ids.stream().distinct().count() != ids.size()) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "중복 없는 활성 근거항목을 1~100개 골라 주세요.");
        }
        List<PdfAnalysis.Definition> definitions = indicators.screeningDefinitions(ids).stream()
                .map(PdfAnalysisService::analysisDefinition).sorted(Comparator.comparingLong(PdfAnalysis.Definition::id)).toList();
        if (definitions.size() != ids.size()) {
            throw new CustomException(ErrorCode.INDICATOR_NOT_FOUND);
        }
        String fileHash;
        try {
            fileHash = files.fingerprint(file.path());
        } catch (CustomException e) {
            throw e;
        } catch (Exception e) {
            throw new CustomException(ErrorCode.UPLOAD_NOT_FOUND);
        }
        // 길이 접두어를 넣어 구분 문자·개행을 포함한 항목도 다른 정의로 식별한다.
        StringBuilder fingerprint = new StringBuilder();
        append(fingerprint, screener.version());
        append(fingerprint, fileHash);
        for (var d : definitions) {
            append(fingerprint, Long.toString(d.id()));
            append(fingerprint, d.framework()); append(fingerprint, d.code()); append(fingerprint, d.name());
            append(fingerprint, d.requirements()); append(fingerprint, d.inputType());
            append(fingerprint, Boolean.toString(d.siteScoped()));
        }
        String requestHash = hash(fingerprint.toString());
        var claim = retry
                ? analyses.claim(uploadId, upload.orgId(), actor.memberId(), requestHash, fileHash, screener.version(), definitions, true)
                : analyses.claim(uploadId, upload.orgId(), actor.memberId(), requestHash, fileHash, screener.version(), definitions);
        if (claim.acquired()) {
            PdfAnalysis.Result result;
            try {
                result = claim.analysis().units().isEmpty()
                        ? screener.analyze(file.path(), file.fileName(), definitions)
                        : screener.analyze(file.path(), file.fileName(), definitions,
                            new PdfAnalysis.Resume(claim.analysis().candidates(), claim.analysis().units()));
                try {
                    if (!fileHash.equals(files.fingerprint(file.path()))) {
                        result = new PdfAnalysis.Result(PdfAnalysis.Status.INVALID_FILE, screener.version(), 0,
                                List.of(), List.of(), "FILE_UNAVAILABLE");
                    }
                } catch (IOException e) {
                    result = new PdfAnalysis.Result(PdfAnalysis.Status.INVALID_FILE, screener.version(), 0,
                            List.of(), List.of(), "FILE_UNAVAILABLE");
                }
            } catch (RuntimeException e) {
                result = new PdfAnalysis.Result(PdfAnalysis.Status.FAILED, screener.version(), 0,
                        List.of(), List.of(), "PROCESSING_FAILED");
            }
            var previous = claim.analysis();
            if (!previous.units().isEmpty()) {
                boolean unsafeSource = result.status() == PdfAnalysis.Status.INVALID_FILE || result.status() == PdfAnalysis.Status.UNSUPPORTED
                        || result.status() == PdfAnalysis.Status.FAILED && PdfAnalysis.sourceError(previous.errorCode());
                boolean changedPrefix = result.candidates().size() < previous.candidates().size()
                        || !result.candidates().subList(0, previous.candidates().size()).equals(previous.candidates());
                var completedUnits = result.units();
                boolean lostUnits = previous.units().stream().filter(u -> u.status() != PdfAnalysis.UnitStatus.FAILED)
                        .anyMatch(u -> !completedUnits.contains(u));
                if (unsafeSource || result.status() == PdfAnalysis.Status.FAILED || changedPrefix || lostUnits) {
                    String errorCode = result.errorCode();
                    if ((result.status() == PdfAnalysis.Status.INVALID_FILE || result.status() == PdfAnalysis.Status.UNSUPPORTED)
                            && !PdfAnalysis.sourceError(errorCode)) {
                        errorCode = result.status() == PdfAnalysis.Status.UNSUPPORTED ? "UNSUPPORTED_FILE" : "FILE_UNAVAILABLE";
                    }
                    if ((changedPrefix || lostUnits) && !unsafeSource && result.status() != PdfAnalysis.Status.FAILED) {
                        errorCode = "INVALID_ANALYZER_OUTPUT";
                    }
                    var warnings = new java.util.ArrayList<>(result.warnings());
                    if (unsafeSource) warnings.add("재시도 원본을 확인하지 못했습니다.");
                    if (PdfAnalysis.sourceError(previous.errorCode()) && !PdfAnalysis.sourceError(errorCode)) {
                        if (errorCode != null) warnings.add(errorCode);
                        errorCode = previous.errorCode();
                    }
                    boolean hasProgress = !previous.candidates().isEmpty() || previous.units().stream()
                            .anyMatch(u -> u.status() != PdfAnalysis.UnitStatus.FAILED);
                    result = new PdfAnalysis.Result(hasProgress ? PdfAnalysis.Status.PARTIAL : result.status(),
                            screener.version(), previous.pageCount(),
                            previous.candidates(), warnings.stream().distinct().toList(),
                            errorCode, previous.units());
                }
            }
            analyses.complete(previous.id(), claim.token(), result);
        }
        return read(actor, claim.analysis().id());
    }

    public PdfAnalysis read(Actor actor, long id) {
        PdfAnalysis analysis = analyses.find(id).orElseThrow(() -> new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND));
        materials.checkUploadRead(actor, analysis.uploadId());
        if (actor.role() == MemberRole.CORP && (actor.orgId() == null || actor.orgId() != analysis.orgId())) {
            throw new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        }
        return analysis;
    }

    public PdfAnalysis.RangeEvidence registerRanges(Actor actor, long id, int ordinal, Long siteId,
            List<Integer> rangeOrdinals) {
        if (actor.role() != MemberRole.CONSULTANT && actor.role() != MemberRole.ADMIN) {
            throw new CustomException(ErrorCode.FORBIDDEN, "컨설턴트와 관리자만 원문을 검토해 범위를 등록할 수 있습니다.");
        }
        var analysis = read(actor, id);
        if (analysis.status() != PdfAnalysis.Status.SUCCEEDED && analysis.status() != PdfAnalysis.Status.PARTIAL) {
            throw new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        }
        var candidate = rangeCandidate(analysis, ordinal);
        if (PdfAnalysis.sourceError(analysis.errorCode())) {
            throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND);
        }
        var definition = indicators.activeDefinition(candidate.indicatorId())
                .orElseThrow(() -> new CustomException(ErrorCode.INDICATOR_NOT_FOUND));
        var current = indicators.screeningDefinitions(List.of(candidate.indicatorId())).stream()
                .map(PdfAnalysisService::analysisDefinition).toList();
        var captured = analysis.indicators().stream().filter(d -> d.id() == candidate.indicatorId()).findFirst();
        if (current.size() != 1 || captured.isEmpty() || !current.get(0).equals(captured.get())) {
            throw new CustomException(ErrorCode.PDF_ANALYSIS_DEFINITION_CHANGED);
        }
        if (!"corp".equals(definition.evidenceRule()) || definition.siteScoped() != (siteId != null)) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "기업 입력 지표와 해당 사업장 범위를 확인해 주세요.");
        }
        checkSite(analysis, siteId);
        materials.checkAnalysis(actor, analysis.uploadId());
        materials.checkEvidenceLink(actor,analysis.uploadId(),siteId,candidate.indicatorId());
        if (rangeOrdinals == null || rangeOrdinals.isEmpty() || rangeOrdinals.size() > 50
                || rangeOrdinals.stream().anyMatch(n -> n == null || n < 0 || n >= candidate.visualRanges().size())
                || rangeOrdinals.stream().distinct().count() != rangeOrdinals.size()) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "원문과 대조한 측정 범위를 중복 없이 골라 주세요.");
        }
        var ranges = rangeOrdinals.stream().sorted().map(candidate.visualRanges()::get).toList();
        if (ranges.stream().anyMatch(range -> range.status() != PdfAnalysis.RangeStatus.OCR_MATCHED)) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "OCR에서 대조된 측정 범위만 공시 근거로 등록할 수 있습니다.");
        }
        try (var file = uploads.download(actor, analysis.uploadId())) {
            if (!analysis.fileSha256().equals(files.fingerprint(file.path()))) {
                throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND);
            }
        } catch (IOException e) {
            throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND);
        }
        var existing = analyses.findRangeEvidence(analysis.orgId(), id, ordinal, siteId);
        if (existing.isPresent()) {
            if (!existing.get().details().ranges().equals(ranges))
                throw new CustomException(ErrorCode.PDF_RANGE_ALREADY_REGISTERED);
            return existing.get();
        }
        if (!analysis.extractor().equals(screener.version())) {
            throw new CustomException(ErrorCode.PDF_ANALYSIS_VERSION_CHANGED);
        }
        String rangeText = ranges.stream().map(range -> "%s %s ~ %s %s (%s, PDF %d쪽)".formatted(
                range.metric(), range.lowerBound().toPlainString(), range.upperBound().toPlainString(),
                range.unit(), range.period(), range.page())).collect(Collectors.joining("\n"));
        String text = "원문 상태: " + candidate.statementKind() + "\n원문: " + candidate.quote()
                + (candidate.period() == null ? "" : "\n원문 기간: " + candidate.period())
                + (candidate.scope() == null ? "" : "\n원문 대상: " + candidate.scope())
                + "\n대조 범위:\n" + rangeText;
        var saved = analyses.registerRanges(analysis, candidate, siteId, text,
                new PdfAnalysis.RangeDetails(id, ordinal, actor.memberId(), ranges,
                        candidate.statementKind(), candidate.quote(), candidate.period(), candidate.scope()));
        if (!saved.details().ranges().equals(ranges)) {
            throw new CustomException(ErrorCode.PDF_RANGE_ALREADY_REGISTERED);
        }
        return saved;
    }

    public PdfAnalysis.RangeEvidence readRangeEvidence(Actor actor, long id, int ordinal, Long siteId) {
        var analysis = read(actor, id);
        rangeCandidate(analysis, ordinal);
        checkSite(analysis, siteId);
        return analyses.findRangeEvidence(analysis.orgId(), id, ordinal, siteId)
                .orElseThrow(() -> new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND));
    }

    private static PdfAnalysis.Candidate rangeCandidate(PdfAnalysis analysis, int ordinal) {
        if (ordinal < 0 || ordinal >= analysis.candidates().size()) {
            throw new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        }
        return analysis.candidates().get(ordinal);
    }

    private void checkSite(PdfAnalysis analysis, Long siteId) {
        if (siteId != null && !sites.belongsToOrg(siteId, analysis.orgId())) {
            throw new CustomException(ErrorCode.SITE_NOT_FOUND);
        }
    }

    public List<PdfAnalysis> list(Actor actor, long uploadId) {
        // 볼 수 있는 첨부인지만 확인한다. 파일은 읽지 않으므로 바로 놓아 준다
        uploads.download(actor, uploadId).close();
        return analyses.findByUpload(uploadId);
    }

    public byte[] page(Actor actor,long uploadId,int page) {
        return render(uploads.download(actor,uploadId),page,null);
    }

    public byte[] analysisPage(Actor actor,long analysisId,int page) {
        var analysis=read(actor,analysisId);
        return render(uploads.download(actor,analysis.uploadId()),page,analysis.fileSha256());
    }

    /** 넘겨받은 사본은 이 메서드가 닫는다(쪽 그림을 만들 때까지만 쓴다). */
    private byte[] render(UploadService.Download file,int page,String expectedHash) {
        try(file) {
        if(page<1 || page>PdfAnalysis.MAX_PAGE_COUNT) throw new CustomException(ErrorCode.INVALID_REQUEST,"PDF 페이지는 1~500 사이로 골라 주세요.");
        try {
            if(expectedHash!=null && !expectedHash.equals(files.fingerprint(file.path()))) {
                throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND);
            }
            return screener.renderPage(file.path(),file.fileName(),page,expectedHash)
                    .orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND));
        } catch(IOException e) {
            throw new CustomException(ErrorCode.UPLOAD_PAGE_NOT_FOUND);
        } catch(CustomException e) {
            throw e;
        } catch(RuntimeException e) {
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        }
        }
    }

    private static void append(StringBuilder b, String value) {
        if (value == null) b.append("-1:"); else b.append(value.length()).append(':').append(value);
    }

    private static PdfAnalysis.Definition analysisDefinition(IndicatorInputService.ScreeningDefinition d) {
        return new PdfAnalysis.Definition(d.id(), d.framework(), d.code(), d.name(), d.requirements(),
                d.inputType(), d.siteScoped());
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.");
        }
    }
}
