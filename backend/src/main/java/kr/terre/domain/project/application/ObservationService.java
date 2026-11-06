package kr.terre.domain.project.application;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.project.model.ObservationCsv;
import kr.terre.domain.project.model.ObservationRepository;
import kr.terre.domain.project.model.Project;
import kr.terre.domain.project.model.ProjectRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import kr.terre.global.security.permission.RequireRole;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class ObservationService {
    public static final int MAX_BYTES = 20 * 1024 * 1024;
    public static final int RECENT_ROWS = 200;
    public static final int POINT_LIMIT = 20_000;
    private final ProjectRepository projects;
    private final ObservationRepository observations;

    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public Detail detail(Actor actor, long projectId) {
        return new Detail(project(projectId), observations.counts(projectId), observations.recent(projectId, RECENT_ROWS));
    }
    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    public Points points(Actor actor, long projectId) {
        project(projectId);
        return new Points(observations.counts(projectId).withCoordinates(), POINT_LIMIT, observations.points(projectId, POINT_LIMIT));
    }
    @RequireRole({MemberRole.CONSULTANT, MemberRole.ADMIN})
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Upload upload(Actor actor, long projectId, String filename, long declaredSize, InputStream input) {
        if (!observations.lockProject(projectId)) throw new CustomException(ErrorCode.PROJECT_NOT_FOUND);
        if (declaredSize <= 0 || declaredSize > MAX_BYTES) throw new CustomException(ErrorCode.INVALID_REQUEST, "20MiB 이하 CSV 파일을 올려 주세요.");
        String safeName = safeName(filename);
        if (!safeName.toLowerCase(java.util.Locale.ROOT).endsWith(".csv"))
            throw new CustomException(ErrorCode.OBSERVATION_FILE_INVALID);
        byte[] bytes;
        try { bytes = input.readNBytes(MAX_BYTES + 1); }
        catch (IOException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
        if (bytes.length == 0 || bytes.length > MAX_BYTES) throw new CustomException(ErrorCode.INVALID_REQUEST, "20MiB 이하 CSV 파일을 올려 주세요.");
        var parsed = ObservationCsv.parse(bytes, LocalDate.now(ZoneId.of("Asia/Seoul")));
        if (!parsed.ok()) {
            observations.log(projectId, actor.memberId(), safeName, bytes.length, false, null, "CSV 검증 오류 " + parsed.errorCount() + "행");
            return new Upload(false, 0, 0, 0, 0, 0, 0, parsed.errors(), parsed.errorCount());
        }
        var rows = parsed.rows();
        var names = rows.stream().map(ObservationCsv.Row::speciesName).distinct().toList();
        var matches = observations.matchNames(names);
        int uploadNo = observations.nextUploadNo(projectId);
        observations.insertAll(projectId, uploadNo, rows, matches);
        int withCoordinates = (int) rows.stream().filter(row -> row.lat() != null).count();
        int graded = (int) rows.stream().filter(row -> matches.containsKey(row.speciesName()) && matches.get(row.speciesName()).grade() != null).count();
        int unmatched = (int) names.stream().filter(name -> !matches.containsKey(name)).count();
        observations.log(projectId, actor.memberId(), safeName, bytes.length, true, rows.size(), "업로드 " + uploadNo + "회차");
        return new Upload(true, uploadNo, rows.size(), withCoordinates, rows.size() - withCoordinates, graded, unmatched, List.of(), 0);
    }
    private Project project(long projectId) {
        return projects.find(projectId).orElseThrow(() -> new CustomException(ErrorCode.PROJECT_NOT_FOUND));
    }
    private static String safeName(String filename) {
        if (filename == null) return "";
        String name = filename.replace('\\', '/');
        name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
        if (name.length() > 300) throw new CustomException(ErrorCode.INVALID_REQUEST, "파일 이름은 300자 이하여야 합니다.");
        return name;
    }
    public record Detail(Project project, ObservationRepository.Counts counts, List<ObservationRepository.Observation> recent) {}
    public record Points(long withCoordinates, int limit, List<ObservationRepository.Observation> points) {}
    public record Upload(boolean saved, int uploadNo, int rows, int withCoordinates, int withoutCoordinates, int graded,
                         int unmatched, List<ObservationCsv.RowError> errors, int errorCount) {}
}
