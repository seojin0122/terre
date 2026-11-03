package kr.terre.domain.species.application;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import kr.terre.TerreProperties;
import kr.terre.domain.evidence.model.FileStore;
import kr.terre.domain.evidence.model.UploadFileType;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.project.model.ProjectRepository;
import kr.terre.domain.species.model.CandidateRepository;
import kr.terre.domain.species.model.CandidateRepository.DocumentUpload;
import kr.terre.domain.species.model.DocumentSpeciesScreener;
import kr.terre.domain.species.model.DocumentSpeciesScreener.Mention;
import kr.terre.domain.species.model.DocumentSpeciesScreener.Name;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.InputStreamSource;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DocumentCandidateService {
    private static final Pattern LOCATION_TEXT = Pattern.compile(
            "\\p{N}|위도|경도|좌표|동경|북위|서경|남위|\\b(?:gps|latitude|longitude|lat|lon|lng|utm|mgrs)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern PDF_REF = Pattern.compile("p\\.([1-9][0-9]{0,2})");
    private static final Pattern DOCX_REF = Pattern.compile("단락 ([1-9][0-9]{0,4})-([1-9][0-9]{0,4})");

    private final ProjectRepository projects;
    private final CandidateRepository candidates;
    private final FileStore files;
    private final DocumentSpeciesScreener screener;
    private final TerreProperties properties;

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public ExtractResult upload(Actor actor, long projectId, String originalName, long size, InputStreamSource content) {
        var project = projects.find(projectId).orElseThrow(() -> new CustomException(ErrorCode.PROJECT_NOT_FOUND));
        String name = originalName == null ? "" : originalName.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cc}\\p{Cf}]", "").strip();
        String extension = UploadFileType.extension(name);
        String displayName = name.length() <= 300 && !name.isEmpty() && !LOCATION_TEXT.matcher(name).find()
                ? name : "후보 문서" + (extension.equals("pdf") || extension.equals("docx") ? "." + extension : "");
        var attempt = new DocumentUpload(projectId, project.regionCode(), actor.memberId(), displayName, size, null, null);
        FileStore.Stored stored = null;
        boolean retained = false;
        try {
            if (size <= 0 || name.length() > 300) throw new CustomException(ErrorCode.INVALID_REQUEST, "파일 이름과 내용을 확인해 주세요.");
            if (size > UploadFileType.MAX_BYTES) throw new CustomException(ErrorCode.UPLOAD_TOO_LARGE);
            if (!extension.equals("pdf") && !extension.equals("docx")) throw unsupported();
            try (var head = content.getInputStream()) {
                if (!UploadFileType.contentMatches(extension, head.readNBytes(8))) throw unsupported();
            }
            try (var input = content.getInputStream()) {
                stored = files.save(project.orgId(), extension, input);
            }
            if (stored.sizeBytes() != size) throw new CustomException(ErrorCode.CANDIDATE_DOCUMENT_INVALID);
            var root = Path.of(properties.uploadDir()).toAbsolutePath().normalize();
            var path = Path.of(stored.storagePath()).toAbsolutePath().normalize();
            if (!path.startsWith(root) || !path.toRealPath().startsWith(root.toRealPath()))
                throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
            var dictionary = candidates.endangeredNames();
            if (dictionary.size() > 5000) throw new CustomException(ErrorCode.CANDIDATE_DOCUMENT_LIMIT);
            var result = screener.extract(path, displayName, dictionary);
            String fileKind = extension.toUpperCase(Locale.ROOT);
            var mentions = validate(result, fileKind, dictionary);
            var upload = new DocumentUpload(projectId, project.regionCode(), actor.memberId(), displayName, size,
                    stored.sha256(), root.relativize(path).toString().replace('\\', '/'));
            int created = candidates.insertDocument(upload, result.extractor(), mentions);
            retained = created > 0;
            return new ExtractResult(displayName, result.fileKind(), result.units(), result.extractor(), mentions.size(),
                    created, mentions.size() - created, result.warnings());
        } catch (IOException | RuntimeException error) {
            try { candidates.logDocumentFailure(attempt); }
            catch (CustomException ignored) { /* Preserve the original upload failure. */ }
            if (error instanceof CustomException custom) throw custom;
            throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
        } finally {
            if (!retained && stored != null) files.delete(stored.storagePath());
        }
    }

    private static List<Mention> validate(DocumentSpeciesScreener.Result result, String kind, List<Name> dictionary) {
        int maxUnits = kind.equals("PDF") ? 100 : 20_000;
        if (result == null || !kind.equals(result.fileKind()) || !DocumentSpeciesScreener.EXTRACTOR.equals(result.extractor())
                || result.units() < 0 || result.units() > maxUnits || result.mentions() == null
                || result.mentions().size() > DocumentSpeciesScreener.MAX_MENTIONS || result.warnings() == null
                || !(result.warnings().isEmpty() || (result.warnings().equals(List.of("NO_TEXT")) && result.mentions().isEmpty())))
            throw invalidResult();
        var names = dictionary.stream().collect(Collectors.toMap(Name::ktsn, Function.identity()));
        var seen = new HashSet<List<String>>();
        return result.mentions().stream().map(mention -> {
            if (mention == null || mention.ktsn() == null || mention.page() == null || mention.count() < 1
                    || mention.count() > 160_000 || !validRef(mention.page(), kind, result.units())
                    || !seen.add(List.of(mention.ktsn(), mention.page()))) throw invalidResult();
            var name = names.get(mention.ktsn());
            if (name == null || !name.name().equals(mention.name()) || !Objects.equals(name.grade(), mention.grade()))
                throw invalidResult();
            String quote = mention.quote();
            if (quote != null && (quote.length() > 400 || quote.codePoints().anyMatch(Character::isISOControl)
                    || LOCATION_TEXT.matcher(quote).find())) quote = null;
            return new Mention(name.ktsn(), name.name(), name.grade(), mention.page(), mention.count(), quote);
        }).toList();
    }

    private static boolean validRef(String ref, String kind, int units) {
        if (kind.equals("PDF")) {
            var page = PDF_REF.matcher(ref);
            return page.matches() && Integer.parseInt(page.group(1)) <= units;
        }
        var group = DOCX_REF.matcher(ref);
        if (!group.matches()) return false;
        int first = Integer.parseInt(group.group(1)), last = Integer.parseInt(group.group(2));
        return first <= last && last <= units;
    }

    private static CustomException invalidResult() { return new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    private static CustomException unsupported() {
        return new CustomException(ErrorCode.UPLOAD_TYPE_INVALID, "PDF 또는 DOCX 문서를 올려 주세요.");
    }

    public record ExtractResult(String fileName, String fileKind, int units, String extractor,
                                int mentions, int created, int duplicates, List<String> warnings) {}
}
