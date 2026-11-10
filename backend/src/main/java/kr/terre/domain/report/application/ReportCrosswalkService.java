package kr.terre.domain.report.application;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import kr.terre.domain.disclosure.application.IndicatorCrosswalkService;
import kr.terre.domain.disclosure.application.IndicatorCrosswalkService.Definition;
import kr.terre.domain.evidence.application.EvidenceInputService;
import kr.terre.domain.evidence.application.EvidenceInputService.EvidenceCommand;
import kr.terre.domain.evidence.application.EvidenceReportQueryService;
import kr.terre.domain.evidence.application.EvidenceReportQueryService.EvidenceItem;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.organization.application.OrganizationService;
import kr.terre.domain.report.model.CrosswalkLinks;
import kr.terre.domain.report.model.IndicatorFulfillment.Status;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;

/** 대조표의 공식 대응과 기업 전체 판정을 함께 읽고, 기업 공통 수동 근거만 재사용한다. */
@Service
@RequiredArgsConstructor
public class ReportCrosswalkService {
    private final IndicatorCrosswalkService catalog;
    private final ReportItemQueryService reports;
    private final EvidenceReportQueryService evidence;
    private final EvidenceInputService inputs;
    private final OrganizationService organizations;

    public record Link(long indicatorId, String framework, String code, String name, String disclosureCode,
            String rule, String inputType, boolean siteScoped, String status) {}
    public record Row(long indicatorId, String framework, String code, String name, String disclosureCode,
            String rule, String inputType, boolean siteScoped, String status, String crosswalk,
            List<Link> links, List<String> unresolved, boolean hasInput) {}
    public record Reuse(long indicatorId, String code, boolean ok, String message) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Row> table(Actor actor, Long org) {
        return tableScoped(actor,org,null);
    }

    /** Scope the initial permission-aware item query too; do not read unrelated sites before filtering. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public List<Row> tableScoped(Actor actor,Long org,Long siteId) {
        long orgId = targetOrg(actor, org);
        List<Definition> defs = catalog.definitions();
        Map<Long, String> states = new HashMap<>();
        Set<Long> hasInput = new HashSet<>();
        for (String fw : defs.stream().map(Definition::framework).distinct().toList()) {
            reports.items(actor, fw, org, siteId, null).forEach(item -> states.put(item.indicatorId(), status(item.status())));
            evidence.evidenceOf(orgId, fw).stream().filter(ReportCrosswalkService::manual)
                    .forEach(item -> hasInput.add(item.indicatorId()));
        }
        List<CrosswalkLinks.Definition> linkDefs = linkDefs(defs);
        Map<Long, Set<Long>> links = CrosswalkLinks.links(linkDefs);
        Set<String> tnfd = new HashSet<>(), esrs = new HashSet<>();
        defs.forEach(d -> { if ("TNFD".equals(d.framework())) tnfd.add(d.disclosure());
            if ("ESRS_E4".equals(d.framework())) esrs.add(d.disclosure()); });
        List<Row> out = new ArrayList<>();
        for (Definition d : defs) {
            Set<Long> targetIds = links.getOrDefault(d.id(), Set.of());
            String text = d.crossTnfd() != null ? d.crossTnfd() : d.crossEsrs();
            if (targetIds.isEmpty() && text == null) continue;
            List<Link> targetRows = defs.stream().filter(t -> targetIds.contains(t.id())).map(t -> new Link(t.id(),
                    t.framework(), t.code(), t.name(), t.disclosure(), t.rule(), t.inputType(), t.siteScoped(), states.get(t.id()))).toList();
            out.add(new Row(d.id(), d.framework(), d.code(), d.name(), d.disclosure(), d.rule(), d.inputType(),
                    d.siteScoped(), states.get(d.id()), text, targetRows,
                    CrosswalkLinks.unresolved(linkDef(d), tnfd, esrs), hasInput.contains(d.id()) && !d.siteScoped() && "corp".equals(d.rule())));
        }
        return out;
    }

    /** 대상마다 기존 입력 서비스를 거쳐 저장한다. 한 대상 실패가 나머지를 롤백하지 않는다. */
    public List<Reuse> reuse(Actor actor, long sourceId, List<Long> targetIds, Long org) {
        if (actor.role() != MemberRole.CORP && actor.role() != MemberRole.ADMIN) throw new CustomException(ErrorCode.FORBIDDEN);
        long orgId = targetOrg(actor, org);
        List<Definition> defs = catalog.definitions();
        Definition source = defs.stream().filter(d -> d.id() == sourceId).findFirst()
                .orElseThrow(() -> new CustomException(ErrorCode.INDICATOR_NOT_FOUND));
        if (!"corp".equals(source.rule()) || source.siteScoped())
            throw new CustomException(ErrorCode.INVALID_REQUEST, "기업 공통으로 직접 입력한 근거만 재사용할 수 있습니다.");
        EvidenceItem original = evidence.evidenceOf(orgId, source.framework()).stream()
                .filter(e -> e.indicatorId() == sourceId && manual(e)).findFirst()
                .orElseThrow(() -> new CustomException(ErrorCode.INVALID_REQUEST, "이 근거항목에 기업이 넣은 근거가 없습니다."));
        if (targetIds == null || targetIds.isEmpty() || targetIds.stream().anyMatch(id -> id == null || id <= 0))
            throw new CustomException(ErrorCode.INVALID_REQUEST, "근거를 넣을 근거항목을 골라 주세요.");
        Set<Long> allowed = CrosswalkLinks.links(linkDefs(defs)).getOrDefault(sourceId, Set.of());
        List<Reuse> out = new ArrayList<>();
        for (long id : targetIds.stream().distinct().toList()) {
            Definition target = defs.stream().filter(d -> d.id() == id).findFirst().orElse(null);
            String error = target == null || !allowed.contains(id) ? "공식 대응표로 이어진 근거항목이 아닙니다."
                    : !"corp".equals(target.rule()) ? "진단·모니터링으로 채우는 근거항목입니다."
                    : target.siteScoped() ? "사업장별 근거항목이라 사업장마다 넣어 주세요." : null;
            if (error != null) { out.add(new Reuse(id, target == null ? null : target.code(), false, error)); continue; }
            // 원본 재사용은 첨부 삭제를 요청하지 않는다. 원본에 파일이 없으면 대상의 기존 기업 공통 첨부를 보존한다.
            Long effectiveUploadId = original.uploadId() != null ? original.uploadId()
                    : evidence.evidenceOf(orgId, target.framework()).stream()
                        .filter(e -> e.indicatorId() == id && manual(e) && e.uploadId() != null)
                        .map(EvidenceItem::uploadId).findFirst().orElse(null);
            error = "file".equals(target.inputType()) && effectiveUploadId == null ? "파일 근거항목에 넣을 첨부 파일이 없습니다."
                    // 재사용에서는 글을 숫자로 해석하거나 단위를 추측하지 않는다. 직접 입력의 옛 숫자 문자열 호환은 그대로 둔다.
                    : "number".equals(target.inputType()) && original.valueNum() == null
                        ? "원본에 저장된 숫자 값이 없어 숫자 근거항목에 재사용할 수 없습니다. 해당 항목에 직접 입력해 주세요." : null;
            if (error != null) { out.add(new Reuse(id, target.code(), false, error)); continue; }
            try {
                boolean number = "number".equals(target.inputType());
                inputs.saveEvidence(actor, id, new EvidenceCommand(number ? original.valueText() : reusableText(original), number ? original.valueNum() : null,
                        number ? original.unit() : null, effectiveUploadId), orgId, null);
                out.add(new Reuse(id, target.code(), true, source.code() + "의 근거를 넣었습니다."));
            } catch (CustomException ex) { out.add(new Reuse(id, target.code(), false, ex.getMessage())); }
        }
        return out;
    }
    private long targetOrg(Actor actor, Long org) {
        if (actor.role() == MemberRole.CORP && actor.orgId() == null) throw new CustomException(ErrorCode.FORBIDDEN);
        Long id = actor.role() == MemberRole.CORP ? actor.orgId() : org;
        if (id == null || organizations.nameOf(id).isEmpty()) throw new CustomException(ErrorCode.INVALID_REQUEST, "기업을 먼저 골라 주세요.");
        return id;
    }
    private static boolean manual(EvidenceItem item) {
        return item.siteId() == null && "manual".equals(item.originKey())
                && ((item.valueText() != null && !item.valueText().isBlank()) || item.valueNum() != null || item.uploadId() != null);
    }
    /** 글 원문을 먼저 보존한다. 숫자만 저장된 근거는 직접 입력과 같은 표기로 값과 이미 저장된 단위를 함께 옮긴다. */
    private static String reusableText(EvidenceItem item) {
        if (item.valueText() != null && !item.valueText().isBlank()) return item.valueText();
        if (item.valueNum() == null) return null;
        return item.valueNum().toPlainString()
                + (item.unit() == null || item.unit().isBlank() ? "" : " " + item.unit().trim());
    }
    private static CrosswalkLinks.Definition linkDef(Definition d) {
        return new CrosswalkLinks.Definition(d.id(), d.framework(), d.disclosure(), d.crossTnfd(), d.crossEsrs());
    }
    private static List<CrosswalkLinks.Definition> linkDefs(List<Definition> defs) { return defs.stream().map(ReportCrosswalkService::linkDef).toList(); }
    private static String status(Status status) { return switch (status) { case FULFILLED -> "met"; case EXPLAINED -> "explained"; case OPEN -> "unmet"; }; }
}
