package kr.terre.domain.evidence.application;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import kr.terre.domain.disclosure.application.IndicatorInputService;
import kr.terre.domain.evidence.model.PdfAnalysis;
import kr.terre.domain.evidence.model.PdfAnalysisRepository;
import kr.terre.domain.evidence.model.PdfScreener;
import kr.terre.domain.evidence.model.UploadRepository;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/** 파일 권한과 현재 항목을 검사한 뒤 짧게 실행을 확보하고, DB 잠금 없이 분석한다. */
@Service
@RequiredArgsConstructor
public class PdfAnalysisService {
    private final UploadService uploads;
    private final kr.terre.domain.evidence.model.FileStore files;
    private final UploadRepository uploadRepository;
    private final IndicatorInputService indicators;
    private final PdfAnalysisRepository analyses;
    private final PdfScreener screener;

    public PdfAnalysis analyze(Actor actor, long uploadId, List<Long> ids) {
        var file = uploads.download(actor, uploadId);
        var upload = uploadRepository.find(uploadId)
                .orElseThrow(() -> new CustomException(ErrorCode.UPLOAD_NOT_FOUND));
        if (ids == null || ids.isEmpty() || ids.size() > 100 || ids.stream().anyMatch(i -> i == null || i <= 0)
                || ids.stream().distinct().count() != ids.size()) {
            throw new CustomException(ErrorCode.INVALID_REQUEST, "중복 없는 활성 근거항목을 1~100개 골라 주세요.");
        }
        List<PdfAnalysis.Definition> definitions = indicators.screeningDefinitions(ids).stream()
                .map(d -> new PdfAnalysis.Definition(d.id(), d.framework(), d.code(), d.name(), d.requirements(),
                        d.inputType(), d.siteScoped())).sorted(Comparator.comparingLong(PdfAnalysis.Definition::id)).toList();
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
        var claim = analyses.claim(uploadId, upload.orgId(), actor.memberId(), hash(fingerprint.toString()),
                fileHash, screener.version(), definitions);
        if (claim.acquired()) {
            PdfAnalysis.Result result;
            try {
                result = screener.analyze(file.path(), file.fileName(), definitions);
            } catch (RuntimeException e) {
                result = new PdfAnalysis.Result(PdfAnalysis.Status.FAILED, screener.version(), 0,
                        List.of(), List.of(), "PROCESSING_FAILED");
            }
            analyses.complete(claim.analysis().id(), claim.token(), result);
        }
        return read(actor, claim.analysis().id());
    }

    public PdfAnalysis read(Actor actor, long id) {
        PdfAnalysis analysis = analyses.find(id).orElseThrow(() -> new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND));
        if (actor.role() == MemberRole.CORP && (actor.orgId() == null || actor.orgId() != analysis.orgId())) {
            throw new CustomException(ErrorCode.PDF_ANALYSIS_NOT_FOUND);
        }
        return analysis;
    }

    public List<PdfAnalysis> list(Actor actor, long uploadId) {
        uploads.download(actor, uploadId);
        return analyses.findByUpload(uploadId);
    }

    public byte[] page(Actor actor,long uploadId,int page) {
        return render(uploads.download(actor,uploadId),page,null);
    }

    public byte[] analysisPage(Actor actor,long analysisId,int page) {
        var analysis=read(actor,analysisId);
        return render(uploads.download(actor,analysis.uploadId()),page,analysis.fileSha256());
    }

    private byte[] render(UploadService.Download file,int page,String expectedHash) {
        if(page<1 || page>100) throw new CustomException(ErrorCode.INVALID_REQUEST,"PDF 페이지는 1~100 사이로 골라 주세요.");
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

    private static void append(StringBuilder b, String value) {
        if (value == null) b.append("-1:"); else b.append(value.length()).append(':').append(value);
    }

    private static String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다.");
        }
    }
}
