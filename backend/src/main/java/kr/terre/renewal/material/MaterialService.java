package kr.terre.renewal.material;

import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.material.MaterialRepository.ClaimedUpload;
import kr.terre.renewal.material.MaterialRepository.MaterialHead;
import kr.terre.renewal.material.MaterialRepository.RevisionHead;
import kr.terre.renewal.material.MaterialRepository.StoredFile;
import kr.terre.renewal.material.MaterialRepository.StoredValue;
import kr.terre.renewal.material.MaterialViews.FileRef;
import kr.terre.renewal.material.MaterialViews.MaterialDetail;
import kr.terre.renewal.material.MaterialViews.MaterialRequest;
import kr.terre.renewal.material.MaterialViews.MaterialSummary;
import kr.terre.renewal.material.MaterialViews.ReferenceRequest;
import kr.terre.renewal.material.MaterialViews.RegisterResult;
import kr.terre.renewal.material.MaterialViews.SurveyRow;
import kr.terre.renewal.material.MaterialViews.SurveyRowRequest;
import kr.terre.renewal.material.MaterialViews.ValueReviewRequest;
import kr.terre.renewal.material.MaterialViews.ValueSource;
import kr.terre.renewal.material.extract.Extraction;
import kr.terre.renewal.material.extract.ExtractionFailed;
import kr.terre.renewal.material.extract.MaterialExtractors;
import kr.terre.renewal.material.extract.WorkbookCells;
import kr.terre.renewal.material.UploadRules;
import kr.terre.renewal.security.Actor;
import kr.terre.renewal.material.RenewalSiteAccess;
import kr.terre.renewal.material.RenewalSiteAccess.SiteRow;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 사업장 자료 등록 · 조회.
 * 자료는 진단 계산과 공시 근거에 들어가지 않는다(판정 규칙은 회사 확인 전). 그래서 올리거나 다시 올려도 과거 진단 · 내보낸 보고서는 그대로다.
 * 재업로드는 새 판을 만들고, 읽기에 성공한 뒤에만 지금 판을 옮긴다. 실패한 판은 이력에 남고 지금 값은 그대로다.
 */
@Service("renewalMaterialService")
public class MaterialService {

    private static final Logger log = LoggerFactory.getLogger(MaterialService.class);
    private static final int MAX_FILES = 40;
    private static final long MAX_PARSE_BYTES = 64L * 1024 * 1024;
    private static final Set<String> CRITERIA = Set.of("MET", "NOT_MET", "NOT_APPLICABLE", "UNKNOWN");
    private static final Set<String> STATES = Set.of("VALUE", "NOT_APPLICABLE", "NOT_ASSESSED", "EMPTY");

    private final MaterialRepository repo;
    private final RenewalSiteAccess sites;
    private final MaterialExtractors extractors;
    private final kr.terre.global.storage.AttachmentStore store;
    private final LegacyMaterialBridge legacy;
    private final MaterialEvidenceService evidence;

    public MaterialService(MaterialRepository repo, RenewalSiteAccess sites, MaterialExtractors extractors, kr.terre.global.storage.AttachmentStore store, LegacyMaterialBridge legacy, MaterialEvidenceService evidence) {
        this.repo = repo;
        this.sites = sites;
        this.extractors = extractors;
        this.store = store;
        this.legacy = legacy;
        this.evidence = evidence;
    }

    public List<MaterialSummary> listSite(Actor actor, long siteId) {
        if (actor.isConsultant()) return repo.consultantDocuments(actor.userId(), siteId, null);
        SiteRow site = sites.get(siteId, actor);
        legacy.importSite(actor, siteId);
        return repo.summariesOfSite(site.id()).stream().filter(m -> MaterialAccess.canRead(actor, m.orgId(), m.kind())).toList();
    }

    /** 기업 담당자: 자기 기업 전체. 보고서 화면의 참고 표시에 쓴다 */
    public List<MaterialSummary> listOrg(Actor actor) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        legacy.importOrg(actor);
        return repo.summariesOfOrg(actor.orgId());
    }

    /** 관리자: 사후환경영향조사만 */
    public List<MaterialSummary> listForAdmin(Actor actor) {
        legacy.importAdmin(actor);
        return repo.summariesOfKind(MaterialKinds.POST_EIA);
    }

    public MaterialDetail detail(Actor actor, long id, Integer revisionNo) {
        MaterialHead head = readable(actor, id);
        Long revisionId = head.currentRevisionId();
        if (revisionNo != null && actor.isConsultant()) {
            if (repo.revision(revisionId).filter(r -> r.revisionNo() == revisionNo).isEmpty()) throw notFound();
        } else if (revisionNo != null) {
            revisionId = repo.revisions(id, head.currentRevisionId()).stream().filter(r -> r.revisionNo() == revisionNo).map(MaterialViews.RevisionRow::id)
                    .findFirst().orElseThrow(() -> notFound());
        }
        if (revisionId == null) throw notFound();
        return detailOf(actor, head, revisionId);
    }

    private MaterialDetail detailOf(Actor actor, MaterialHead head, long revisionId) {
        RevisionHead r = repo.revision(revisionId).orElseThrow(MaterialService::notFound);
        MaterialSummary summary = repo.summary(head.id()).orElse(null);
        boolean editable = actor.isCorp() && !head.archived() && head.currentRevisionId() != null && head.currentRevisionId() == revisionId;
        List<String> notes = r.extractNotes() == null || r.extractNotes().isBlank() ? List.of() : Arrays.asList(r.extractNotes().split("\n"));
        List<MaterialViews.FileRow> files = repo.files(r.id());
        if (actor.isConsultant()) {
            files = files.stream().filter(f -> originalAnalysisFile(f.role(), f.mime()))
                    .map(f -> new MaterialViews.FileRow(f.id(), f.role(), f.fileName(), f.mime(), f.sizeBytes(), f.sha256(), null)).toList();
            return new MaterialDetail(summary, false, r.id(), r.revisionNo(), r.reportYear(), null, null, null,
                    r.status(), null, null, List.of(), files, List.of(), List.of(), List.of(), List.of());
        }
        return new MaterialDetail(summary, editable, r.id(), r.revisionNo(), r.reportYear(), r.surveyRound(), r.surveyScope(), r.referenceDate(), r.status(),
                r.extractMessage(), r.mappingVersion(), notes, files, repo.values(r.id()), repo.surveyRows(r.id()), repo.revisions(head.id(), head.currentRevisionId()), evidence.links(actor, head));
    }

    public List<MaterialSummary> consultantDocuments(Actor actor, long projectId) {
        if (!actor.isConsultant()) throw new ApiException(HttpStatus.FORBIDDEN, "컨설턴트만 조회할 수 있습니다");
        return repo.consultantDocuments(actor.userId(), null, projectId);
    }

    public MaterialViews.ConsultantShare consultantShare(Actor actor, long id) {
        MaterialAccess.requireCorp(actor);
        return shareView(readable(actor, id));
    }

    @Transactional
    public MaterialViews.ConsultantShare shareWithConsultant(Actor actor, long id, MaterialViews.ConsultantShareRequest request) {
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        if (request.revisionId() != head.currentRevisionId()) {
            throw new ApiException(HttpStatus.CONFLICT, "문서의 새 판이 등록되었습니다. 다시 확인해 주세요");
        }
        var share = shareView(head);
        Long projectId = request.projectId();
        if (projectId != null && share.projects().stream().noneMatch(p -> p.id() == projectId)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "이 사업장의 담당 프로젝트를 골라 주세요");
        }
        repo.shareWithConsultant(head.currentRevisionId(), projectId);
        return new MaterialViews.ConsultantShare(share.revisionId(), projectId, share.projects());
    }

    private MaterialViews.ConsultantShare shareView(MaterialHead head) {
        if (!MaterialKinds.DOCUMENT.equals(head.kind()) || head.currentRevisionId() == null) throw notFound();
        return new MaterialViews.ConsultantShare(head.currentRevisionId(), repo.consultantProject(head.currentRevisionId()),
                repo.shareableProjects(head.orgId(), head.siteId()));
    }

    @Transactional
    public RegisterResult create(Actor actor, long siteId, MaterialRequest req) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        SiteRow site = sites.lockForMaterial(siteId, actor);
        String kind = req.kind();
        if (kind == null || !MaterialKinds.ALL.contains(kind)) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "이 자료 종류는 등록할 수 없습니다. 사후환경영향조사 · IBAT · WWF BRF · 문서만 받습니다");
        }
        Reference reference = reference(kind, req.reportYear(), req.surveyRound(), req.surveyScope(), req.referenceDate());
        long materialId = repo.insertMaterial(site.orgId(), site.id(), kind, actor.userId());
        MaterialHead head = new MaterialHead(materialId, site.orgId(), site.id(), kind, null, false);
        Saved saved = saveRevision(actor, head, reference, req, List.of());
        if (MaterialKinds.DOCUMENT.equals(kind)) nameDocument(head, saved.revisionId(), req.title());
        // 처음 등록은 읽기에 실패해도 원본을 남겨 두고 다시 올릴 수 있게 한다
        repo.setCurrent(materialId, saved.revisionId());
        head = new MaterialHead(materialId, site.orgId(), site.id(), kind, saved.revisionId(), false);
        return new RegisterResult(detailOf(actor, head, saved.revisionId()), true, saved.message(), saved.warnings());
    }

    @Transactional
    public RegisterResult reupload(Actor actor, long id, MaterialRequest req) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        RevisionHead current = repo.revision(head.currentRevisionId()).orElseThrow(MaterialService::notFound);
        Reference reference = reference(head.kind(),
                req.reportYear() != null ? req.reportYear() : current.reportYear(),
                req.surveyRound() != null ? req.surveyRound() : current.surveyRound(),
                req.surveyScope() != null ? req.surveyScope() : current.surveyScope(),
                req.referenceDate() != null ? req.referenceDate() : current.referenceDate());
        List<Long> keep = req.keepFileIds() == null ? List.of() : req.keepFileIds();
        Saved saved = saveRevision(actor, head, reference, req, keep);
        boolean applied = !MaterialKinds.EXTRACT_FAILED.equals(saved.status());
        if (applied) {
            repo.setCurrent(id, saved.revisionId());
            head = new MaterialHead(id, head.orgId(), head.siteId(), head.kind(), saved.revisionId(), false);
            return new RegisterResult(detailOf(actor, head, saved.revisionId()), true, saved.message(), saved.warnings());
        }
        // 읽지 못했다: 지금 판을 그대로 두고 실패한 판만 이력에 남긴다
        return new RegisterResult(detailOf(actor, head, head.currentRevisionId()), false,
                "새 파일을 읽지 못해 기존 값을 그대로 두었습니다. " + saved.message(), saved.warnings());
    }

    private record Saved(long revisionId, String status, String message, List<String> warnings) {
    }

    static final int TITLE_MAX = 300;

    /** 일반 문서 제목: 입력이 없으면 원본 파일 이름. 같은 사업장에 같은 제목(빈칸 · 대소문자 무시)이 있으면 올리지 않는다 */
    private void nameDocument(MaterialHead head, long revisionId, String input) {
        String title = documentTitle(input, repo.storedFiles(revisionId).stream()
                .filter(f -> MaterialKinds.ORIGINAL.equals(f.role())).map(StoredFile::fileName).findFirst().orElse(null));
        repo.lockSiteTitles(head.siteId());
        if (repo.titleTaken(head.siteId(), title, head.id())) {
            throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_TITLE_TAKEN",
                    "이 사업장에 같은 제목의 문서가 이미 있어요: " + title + ". 다른 제목을 입력해 주세요");
        }
        repo.setTitle(head.id(), title);
    }

    /** 제목 정리: 앞뒤 빈칸 · 연속 빈칸을 줄이고, 비었으면 파일 이름을 쓴다 */
    static String documentTitle(String input, String fileName) {
        String t = input == null ? "" : input.strip().replaceAll("\\s+", " ");
        if (t.isEmpty()) t = fileName == null ? "" : fileName.strip();
        if (t.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "문서 제목을 정할 수 없습니다. 제목을 입력해 주세요");
        if (t.length() > TITLE_MAX) throw new ApiException(HttpStatus.BAD_REQUEST, "제목은 " + TITLE_MAX + "자 이내로 적어 주세요");
        return t;
    }

    /**
     * 일반 문서 완전 삭제: 파일과 그 문서의 AI 분석(후보 · 글자 인식 결과)을 모두 지운다.
     * 이 문서를 출처로 둔 근거가 보고서에 있으면 막는다(보고서 근거가 모르는 사이 빈칸이 되지 않게).
     * 지운 파일 저장 위치를 돌려주고, 파일은 트랜잭션이 끝난 뒤 removeStoredFiles 로 지운다
     */
    @Transactional
    public List<String> deleteDocument(Actor actor, long id) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        if (!MaterialKinds.DOCUMENT.equals(head.kind())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "이 자료는 목록에서 숨기기만 할 수 있습니다");
        }
        int uses = repo.evidenceUses(head.id());
        if (uses > 0) {
            throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_IN_USE",
                    "이 문서를 근거로 쓰는 보고서 항목이 " + uses + "개 있어요. 그 항목의 근거를 먼저 바꾸거나 지운 뒤 삭제해 주세요");
        }
        List<String> paths = repo.storagePaths(head.id());
        int runs = repo.deleteMaterial(head.id());
        List<String> freed = paths.stream().filter(p -> !repo.storagePathUsed(p)).toList();
        repo.deleteUploadRecords(paths);   // Deleted library entries no longer consume this library quota; native historical sources remain protected.
        log.info("문서 삭제 자료={} 분석={} 파일={}", head.id(), runs, freed.size());
        return freed;
    }

    /** 지운 문서의 저장 파일을 지운다(다른 자료가 쓰는 위치는 남긴다). 실패해도 삭제 자체는 되돌리지 않는다 */
    public void removeStoredFiles(List<String> paths) {
        for (String p : paths) {
            try {
                store.delete(p);
            } catch (RuntimeException e) {
                log.warn("삭제한 문서의 저장 파일을 지우지 못함 {}", e.getClass().getSimpleName());
            }
        }
    }

    private record Reference(Integer reportYear, Integer surveyRound, String surveyScope, LocalDate referenceDate) {
    }

    private Saved saveRevision(Actor actor, MaterialHead head, Reference ref, MaterialRequest req, List<Long> keepFileIds) {
        List<FileRef> refs = req.files() == null ? List.of() : req.files();
        if (refs.size() + keepFileIds.size() == 0) throw new ApiException(HttpStatus.BAD_REQUEST, "원본 파일을 한 개 이상 올려 주세요");
        if (refs.size() + keepFileIds.size() > MAX_FILES) throw new ApiException(HttpStatus.BAD_REQUEST, "자료 한 건에는 파일을 " + MAX_FILES + "개까지 둘 수 있습니다");

        List<StoredFile> kept = new ArrayList<>();
        if (!keepFileIds.isEmpty()) {
            Map<Long, StoredFile> currentFiles = new HashMap<>();
            for (StoredFile f : repo.storedFiles(head.currentRevisionId())) currentFiles.put(f.id(), f);
            for (Long fileId : new HashSet<>(keepFileIds)) {
                StoredFile f = currentFiles.get(fileId);
                if (f == null) throw new ApiException(HttpStatus.BAD_REQUEST, "남길 파일이 지금 자료에 없습니다");
                kept.add(f);
            }
        }

        List<UUID> tokens = new ArrayList<>();
        Map<UUID, String> roles = new HashMap<>();
        for (FileRef r : refs) {
            UUID token;
            try {
                token = UUID.fromString(String.valueOf(r.token()));
            } catch (IllegalArgumentException e) {
                throw new ApiException(HttpStatus.BAD_REQUEST, "파일 표가 올바르지 않습니다");
            }
            if (roles.put(token, r.role()) != null) throw new ApiException(HttpStatus.BAD_REQUEST, "같은 파일을 두 번 넣었습니다");
            tokens.add(token);
        }
        List<ClaimedUpload> claimed = repo.claimUploads(head.orgId(), tokens);
        if (claimed.size() != tokens.size()) {
            throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_UPLOAD_NOT_READY", "올리기를 마치지 않았거나 이미 쓴 파일이 있습니다. 파일을 다시 올려 주세요");
        }

        int xlsxCount = 0;
        for (ClaimedUpload c : claimed) {
            String role = roles.get(c.token());
            checkRole(head.kind(), role, c.extension());
            if (MaterialKinds.SOURCE_XLSX.equals(role)) xlsxCount++;
        }
        for (StoredFile f : kept) if (MaterialKinds.SOURCE_XLSX.equals(f.role())) xlsxCount++;
        if (xlsxCount > 1) throw new ApiException(HttpStatus.BAD_REQUEST, "값을 읽을 Excel 은 한 개만 올려 주세요");

        boolean survey = MaterialKinds.POST_EIA.equals(head.kind());
        String status = survey ? MaterialKinds.MANUAL : MaterialKinds.REGISTERED;
        long revisionId = repo.insertRevision(head.id(), repo.nextRevisionNo(head.id()), ref.reportYear(), ref.surveyRound(), ref.surveyScope(), ref.referenceDate(), status, actor.userId());

        Map<Long, Long> fileMap = new HashMap<>();
        Long xlsxFileId = null;
        String xlsxPath = null;
        List<String> warnings = new ArrayList<>();
        for (StoredFile f : kept) {
            long newId = repo.insertFile(revisionId, f.role(), f.fileName(), f.mime(), f.sizeBytes(), f.sha256(), f.storagePath());
            fileMap.put(f.id(), newId);
            if (MaterialKinds.SOURCE_XLSX.equals(f.role())) {
                xlsxFileId = newId;
                xlsxPath = f.storagePath();
            }
        }
        for (ClaimedUpload c : claimed) {
            String role = roles.get(c.token());
            long newId = repo.insertFile(revisionId, role, c.fileName(), UploadRules.TYPES.get(c.extension()), c.sizeBytes(), c.sha256(), c.storagePath());
            if (MaterialKinds.SOURCE_XLSX.equals(role)) {
                xlsxFileId = newId;
                xlsxPath = c.storagePath();
            }
            int same = repo.sameFileCount(head.siteId(), head.kind(), c.sha256(), head.id());
            if (same > 0) warnings.add("같은 내용의 파일이 이 사업장의 다른 자료에 이미 있습니다: " + c.fileName());
        }

        if (survey && head.currentRevisionId() != null) {
            // 요약표는 새 판으로 옮긴다. 이 행들의 원본 파일을 빼면 위치가 끊기므로 먼저 고치게 한다
            long orphaned = repo.surveyRows(head.currentRevisionId()).stream().filter(r -> !fileMap.containsKey(r.sourceFileId())).count();
            if (orphaned > 0) {
                throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_ROW_NEEDS_FILE", "요약표 " + orphaned + "행이 빼려는 파일을 원본으로 씁니다. 그 행의 원본 위치를 먼저 고쳐 주세요");
            }
            repo.copySurveyRows(head.currentRevisionId(), revisionId, fileMap, actor.userId());
        }

        String message = null;
        String finalStatus = status;
        boolean xlsxKept = kept.stream().anyMatch(f -> MaterialKinds.SOURCE_XLSX.equals(f.role()));
        if (!survey && head.currentRevisionId() != null && xlsxPath == null
                && repo.storedFiles(head.currentRevisionId()).stream().anyMatch(f -> MaterialKinds.SOURCE_XLSX.equals(f.role()))) {
            // 값을 읽은 Excel 을 빼면 지금 값이 사라진다
            throw new ApiException(HttpStatus.BAD_REQUEST, "MATERIAL_SOURCE_NEEDED", "값을 읽을 Excel 을 남기거나 새로 올려 주세요");
        }
        if (!survey && xlsxKept) {
            // Excel 이 그대로다: 다시 읽지 않고 값과 확인 상태를 이어 받는다
            RevisionHead current = repo.revision(head.currentRevisionId()).orElseThrow(MaterialService::notFound);
            repo.copyValues(current.id(), revisionId, fileMap);
            finalStatus = current.status();
            repo.recordExtract(revisionId, finalStatus, current.extractMessage(), current.mappingVersion(), current.extractNotes());
        } else if (!survey && xlsxPath != null) {
            try {
                try (var local = openStored(xlsxPath)) {
                if (Files.size(local.path()) > MAX_PARSE_BYTES) throw new ExtractionFailed("값을 읽을 Excel 이 너무 큽니다. 64MB 이하만 읽습니다");
                Extraction result = extractors.read(head.kind(), local.path());
                repo.insertValues(revisionId, xlsxFileId, result.values());
                finalStatus = MaterialKinds.EXTRACTED;
                repo.recordExtract(revisionId, finalStatus, null, result.mappingVersion(), String.join("\n", result.notes()));
                message = "값 " + result.values().size() + "개를 읽었습니다. 원본과 대조해 확인해 주세요";
                }
            } catch (ExtractionFailed e) {
                finalStatus = MaterialKinds.EXTRACT_FAILED;
                message = e.getMessage();
                repo.recordExtract(revisionId, finalStatus, message, null, null);
            } catch (java.io.IOException | RuntimeException e) {
                // 파일 안의 값이 로그로 나가지 않게 종류만 남긴다
                log.warn("사업장 자료 추출 실패 자료={} 종류={} 오류={}", head.id(), head.kind(), e.getClass().getSimpleName());
                finalStatus = MaterialKinds.EXTRACT_FAILED;
                message = "파일을 읽지 못했습니다. 올바른 내보내기 파일인지 확인해 주세요";
                repo.recordExtract(revisionId, finalStatus, message, null, null);
            }
        }
        log.info("사업장 자료 저장 자료={} 판={} 상태={}", head.id(), revisionId, finalStatus);
        return new Saved(revisionId, finalStatus, message, warnings);
    }

    /** 자료 종류별로 받을 수 있는 파일 역할 · 확장자 */
    private static void checkRole(String kind, String role, String ext) {
        boolean ok;
        boolean image = UploadRules.isOcrImage(UploadRules.TYPES.get(ext));
        if (MaterialKinds.POST_EIA.equals(kind)) ok = MaterialKinds.ORIGINAL.equals(role) && !image;
        else if (MaterialKinds.DOCUMENT.equals(kind)) ok = MaterialKinds.ORIGINAL.equals(role) && ("pdf".equals(ext) || image);
        else ok = (MaterialKinds.SOURCE_XLSX.equals(role) && "xlsx".equals(ext)) || (MaterialKinds.VIEW_PDF.equals(role) && "pdf".equals(ext));
        if (!ok) {
            throw new ApiException(HttpStatus.BAD_REQUEST, MaterialKinds.POST_EIA.equals(kind) ? "사후환경영향조사는 원본 파일만 올립니다"
                    : MaterialKinds.DOCUMENT.equals(kind) ? "문서는 PDF·JPG·JPEG·PNG 원본만 올립니다"
                    : "IBAT · WWF BRF 는 값을 읽을 Excel(.xlsx)과 열람용 PDF 만 올립니다");
        }
    }

    private static Reference reference(String kind, Integer reportYear, Integer surveyRound, String surveyScope, String referenceDate) {
        if (MaterialKinds.POST_EIA.equals(kind)) {
            if (reportYear == null || reportYear < 1990 || reportYear > 2100) throw new ApiException(HttpStatus.BAD_REQUEST, "보고 연도를 입력해 주세요");
            if (surveyRound == null || surveyRound < 1 || surveyRound > 200) throw new ApiException(HttpStatus.BAD_REQUEST, "차년도를 숫자로 입력해 주세요");
            String scope = surveyScope == null ? "" : surveyScope.trim();
            if (scope.isEmpty()) throw new ApiException(HttpStatus.BAD_REQUEST, "보고서가 실제로 다루는 조사 범위를 입력해 주세요");
            // 기존 자료(site_material.report_scope, 3000자)를 다시 올릴 때 거절하지 않도록 같은 폭을 받는다
            if (scope.length() > 3000) throw new ApiException(HttpStatus.BAD_REQUEST, "조사 범위는 3,000자 이내로 적어 주세요");
            return new Reference(reportYear, surveyRound, scope, null);
        }
        if (MaterialKinds.DOCUMENT.equals(kind)) {
            // 일반 문서: 발행 연도만 선택으로 받는다
            if (reportYear != null && (reportYear < 1990 || reportYear > 2100)) throw new ApiException(HttpStatus.BAD_REQUEST, "발행 연도를 확인해 주세요");
            return new Reference(reportYear, null, null, null);
        }
        if (referenceDate == null || referenceDate.isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, MaterialKinds.IBAT.equals(kind) ? "IBAT 분석일을 입력해 주세요" : "내보낸 날짜를 입력해 주세요");
        }
        try {
            return new Reference(null, null, null, LocalDate.parse(referenceDate.trim()));
        } catch (DateTimeParseException e) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "날짜는 YYYY-MM-DD 로 입력해 주세요");
        }
    }

    @Transactional
    public MaterialDetail updateReference(Actor actor, long id, ReferenceRequest req) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        Reference r = reference(head.kind(), req.reportYear(), req.surveyRound(), req.surveyScope(), req.referenceDate());
        repo.updateReference(head.currentRevisionId(), r.reportYear(), r.surveyRound(), r.surveyScope(), r.referenceDate());
        return detailOf(actor, head, head.currentRevisionId());
    }

    /** 목록에서 숨긴다. 파일과 값은 지우지 않는다 */
    @Transactional
    public void archive(Actor actor, long id) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        repo.archive(head.id());
        repo.stopAnalyses(head.id());     // 숨긴 자료의 분석은 멈추고 목록에서도 빠진다
    }

    @Transactional
    public SurveyRow addSurveyRow(Actor actor, long id, SurveyRowRequest raw) {
        MaterialHead head = surveyMaterial(actor, id);
        SurveyRowRequest r = cleanRow(raw, head.currentRevisionId());
        long rowId = repo.insertSurveyRow(head.currentRevisionId(), r, actor.userId());
        return repo.surveyRows(head.currentRevisionId()).stream().filter(x -> x.id() == rowId).findFirst().orElseThrow();
    }

    @Transactional
    public SurveyRow updateSurveyRow(Actor actor, long id, long rowId, SurveyRowRequest raw) {
        MaterialHead head = surveyMaterial(actor, id);
        SurveyRowRequest r = cleanRow(raw, head.currentRevisionId());
        if (repo.updateSurveyRow(rowId, head.currentRevisionId(), r, actor.userId()) == 0) throw notFound();
        return repo.surveyRows(head.currentRevisionId()).stream().filter(x -> x.id() == rowId).findFirst().orElseThrow();
    }

    @Transactional
    public void deleteSurveyRow(Actor actor, long id, long rowId) {
        MaterialHead head = surveyMaterial(actor, id);
        if (repo.deleteSurveyRow(rowId, head.currentRevisionId()) == 0) throw notFound();
    }

    private MaterialHead surveyMaterial(Actor actor, long id) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        if (!MaterialKinds.POST_EIA.equals(head.kind())) throw new ApiException(HttpStatus.BAD_REQUEST, "조사결과 요약표는 사후환경영향조사에만 있습니다");
        return head;
    }

    /** 요약표 칸 폭. 기존 요약표(survey_summary, V28)에서 옮긴 행을 고칠 때 거절하지 않도록 같은 폭을 쓴다(V34) */
    static final int ROW_ITEM_MAX = 300, ROW_PERIOD_MAX = 300, ROW_VALUE_MAX = 2000, ROW_UNIT_MAX = 100, ROW_CRITERION_MAX = 2000,
            ROW_ACTION_MAX = 10000, ROW_METHOD_MAX = 3000;

    private SurveyRowRequest cleanRow(SurveyRowRequest r, long revisionId) {
        String item = text(r.item(), ROW_ITEM_MAX), period = text(r.period(), ROW_PERIOD_MAX),
                baseline = text(r.baselineValue(), ROW_VALUE_MAX), now = text(r.currentValue(), ROW_VALUE_MAX);
        if (item == null) throw new ApiException(HttpStatus.BAD_REQUEST, "항목을 입력해 주세요");
        if (period == null) throw new ApiException(HttpStatus.BAD_REQUEST, "시기를 입력해 주세요");
        if (baseline == null && now == null) throw new ApiException(HttpStatus.BAD_REQUEST, "기준연도 값이나 현재 값 중 하나는 입력해 주세요");
        String met = r.criterionMet() == null ? "UNKNOWN" : r.criterionMet();
        if (!CRITERIA.contains(met)) throw new ApiException(HttpStatus.BAD_REQUEST, "기준 만족 여부 값이 올바르지 않습니다");
        if (r.sourcePage() == null || r.sourcePage() < 1) throw new ApiException(HttpStatus.BAD_REQUEST, "원본 쪽 번호를 입력해 주세요");
        boolean fileOk = r.sourceFileId() != null && repo.files(revisionId).stream().anyMatch(f -> f.id() == r.sourceFileId());
        if (!fileOk) throw new ApiException(HttpStatus.BAD_REQUEST, "원본 파일을 골라 주세요");
        return new SurveyRowRequest(item, period, text(r.baselinePeriod(), 100), baseline, now, text(r.unit(), ROW_UNIT_MAX), text(r.criterion(), ROW_CRITERION_MAX), met,
                text(r.issueCause(), 2000), text(r.actionTaken(), ROW_ACTION_MAX), text(r.method(), ROW_METHOD_MAX), r.sourceFileId(), r.sourcePage());
    }

    private static String text(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String t = value.trim();
        if (t.length() > max) throw new ApiException(HttpStatus.BAD_REQUEST, max + "자 이내로 적어 주세요");
        return t;
    }

    /** 추출값 확인. 지금 판의 값만 바꾼다 */
    @Transactional
    public MaterialDetail reviewValue(Actor actor, long id, long valueId, ValueReviewRequest req) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        StoredValue v = repo.storedValue(valueId).orElseThrow(MaterialService::notFound);
        if (v.materialId() != id || v.revisionId() != head.currentRevisionId()) throw new ApiException(HttpStatus.CONFLICT, "지금 판의 값만 확인할 수 있습니다");
        switch (String.valueOf(req.action())) {
            case "CONFIRM" -> repo.reviewValue(valueId, "CONFIRMED", null, null, null, actor.userId());
            case "EXCLUDE" -> repo.reviewValue(valueId, "EXCLUDED", null, null, null, actor.userId());
            case "RESET" -> repo.reviewValue(valueId, "UNREVIEWED", null, null, null, null);
            case "CORRECT" -> {
                String state = req.state() == null ? "VALUE" : req.state();
                if (!STATES.contains(state)) throw new ApiException(HttpStatus.BAD_REQUEST, "값의 상태가 올바르지 않습니다");
                String value = text(req.text(), 2000);
                if ("VALUE".equals(state) && value == null) throw new ApiException(HttpStatus.BAD_REQUEST, "고칠 값을 입력해 주세요");
                repo.reviewValue(valueId, "CORRECTED", state, "VALUE".equals(state) ? value : null, "VALUE".equals(state) ? number(value) : null, actor.userId());
            }
            default -> throw new ApiException(HttpStatus.BAD_REQUEST, "확인 방법이 올바르지 않습니다");
        }
        return detailOf(actor, head, head.currentRevisionId());
    }

    /** 한 묶음(예: 보호지역 목록)의 확인 전 값을 모두 확인 */
    @Transactional
    public MaterialDetail confirmSection(Actor actor, long id, String section) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        MaterialHead head = editable(actor, id);
        if (section == null || section.isBlank()) throw new ApiException(HttpStatus.BAD_REQUEST, "확인할 묶음을 알려 주세요");
        repo.confirmSection(head.currentRevisionId(), section, actor.userId());
        return detailOf(actor, head, head.currentRevisionId());
    }

    private static BigDecimal number(String value) {
        if (value == null) return null;
        try {
            return new BigDecimal(value.replace(",", "").trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 원본 파일 열기. 판이 지나도 그 판의 파일을 열 수 있다 */
    public StoredFile file(Actor actor, long fileId) {
        if (actor.isConsultant()) {
            StoredFile file = repo.storedFile(fileId).orElseThrow(MaterialService::notFound);
            MaterialHead head = readable(actor, file.materialId());
            if (head.currentRevisionId() != file.revisionId() || !originalAnalysisFile(file.role(), file.mime())) throw notFound();
            return file;
        }
        StoredFile f = repo.storedFile(fileId).filter(x -> MaterialAccess.canRead(actor, x.orgId(), x.kind())).orElseThrow(MaterialService::notFound);
        // Storage keys may point to RustFS/S3; open via AttachmentStore only.
        return f;
    }

    private static boolean originalAnalysisFile(String role, String mime) {
        return MaterialKinds.ORIGINAL.equals(role) && ("application/pdf".equals(mime) || UploadRules.isOcrImage(mime));
    }

    /** 저장한 원본 Excel 의 그 칸을 다시 읽어, 추출한 값과 같은지 보여 준다 */
    public ValueSource valueSource(Actor actor, long valueId) {
        MaterialAccess.rejectConsultant(actor);
        StoredValue v = repo.storedValue(valueId).filter(x -> MaterialAccess.canRead(actor, x.orgId(), x.kind())).orElseThrow(MaterialService::notFound);
        if (v.sourceFileId() == null || v.sourceSheet() == null || v.sourceCell() == null) throw new ApiException(HttpStatus.NOT_FOUND, "이 값에는 Excel 위치가 없습니다");
        StoredFile f = file(actor, v.sourceFileId());
        String stored;
        try {
            try (var local = openStored(f.storagePath())) { stored = WorkbookCells.read(local.path(), v.sourceSheet(), v.sourceCell()); }
        } catch (ExtractionFailed e) {
            throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_SOURCE_UNREADABLE", e.getMessage());
        }
        String extracted = v.extractedText() == null ? "" : v.extractedText();
        return new ValueSource(valueId, f.fileName(), v.sourceSheet(), v.sourceCell(), stored, v.extractedText(), extracted.equals(stored == null ? "" : stored));
    }

    public kr.terre.global.storage.AttachmentStore.LocalCopy openStored(String key) {
        return store.open(key).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "원본 파일이 없습니다"));
    }

    /** Team-native upload reference, reusing the exact stored bytes. */
    public record EvidenceFile(long fileId, long uploadId, long orgId, long siteId, String kind, String fileName) {}
    @Transactional
    public EvidenceFile evidenceFile(Actor actor, long fileId) {
        MaterialAccess.rejectConsultant(actor);
        StoredFile f = file(actor, fileId);
        MaterialHead h = readable(actor, f.materialId());
        long uploadId = legacy.ensureNativeUpload(f, actor.userId());
        return new EvidenceFile(f.id(), uploadId, f.orgId(), h.siteId(), f.kind(), f.fileName());
    }

    @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
    public EvidenceFile consultantEvidenceFile(Actor actor, long fileId, long projectId, long revisionId, String sha256) {
        if (!actor.isConsultant()) throw notFound();
        StoredFile f = repo.storedFile(fileId).orElseThrow(MaterialService::notFound);
        MaterialHead head = repo.lockConsultantDocument(actor.userId(), f.materialId(), projectId)
                .orElseThrow(MaterialService::notFound);
        if (head.currentRevisionId() != revisionId || f.revisionId() != revisionId
                || !originalAnalysisFile(f.role(), f.mime()) || !f.sha256().equals(sha256)) throw notFound();
        long uploadId = legacy.ensureNativeUpload(f, actor.userId());
        return new EvidenceFile(f.id(), uploadId, head.orgId(), head.siteId(), f.kind(), f.fileName());
    }

    private MaterialHead readable(Actor actor, long id) {
        if (actor.isConsultant()) return repo.consultantDocument(actor.userId(), id).orElseThrow(MaterialService::notFound);
        MaterialHead head = repo.head(id).orElseThrow(MaterialService::notFound);
        if (head.archived() || !MaterialAccess.canRead(actor, head.orgId(), head.kind())) throw notFound();
        return head;
    }

    private MaterialHead editable(Actor actor, long id) {
        MaterialHead head = repo.lockHead(id).orElseThrow(MaterialService::notFound);
        if (head.archived() || !actor.isCorp() || actor.orgId() == null || actor.orgId() != head.orgId() || head.currentRevisionId() == null) throw notFound();
        return head;
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "자료를 찾을 수 없습니다");
    }
}
