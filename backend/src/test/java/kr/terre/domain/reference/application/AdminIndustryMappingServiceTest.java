package kr.terre.domain.reference.application;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import kr.terre.domain.member.model.MemberRole;
import kr.terre.domain.reference.infrastructure.workbook.CompanyIndustryMappingFixtures;
import kr.terre.domain.reference.infrastructure.workbook.PoiIndustryMappingWorkbookReader;
import kr.terre.domain.reference.model.CompanyIndustryMappingReader;
import kr.terre.domain.reference.model.CompanyWorkbookApplyRepository;
import kr.terre.domain.reference.model.CompanyWorkbookApplyResult;
import kr.terre.domain.reference.model.CompanyWorkbookFingerprint;
import kr.terre.domain.reference.model.IndustryMappingVersion;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AdminIndustryMappingServiceTest {
    private final Actor admin = new Actor(7, MemberRole.ADMIN, null);
    private final ApplyCompanyWorkbookService apply = mock(ApplyCompanyWorkbookService.class);
    private final CompanyWorkbookApplyRepository repository = mock(CompanyWorkbookApplyRepository.class);
    private final AdminIndustryMappingService service = new AdminIndustryMappingService(
            new PoiIndustryMappingWorkbookReader(), apply, repository);

    @Test
    void 미리보기는_전체_후보와_경로수를_반환하고_DB를_변경하지_않는다() throws Exception {
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(19, true, false);
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110", "35119"));

        var result = service.upload(admin, new ByteArrayInputStream(bytes), "input.xlsx", bytes.length, null, false);

        assertThat(result.valid()).isTrue();
        assertThat(result.applied()).isFalse();
        assertThat(result.versionId()).isNull();
        assertThat(result.fileSha256()).isEqualTo(CompanyWorkbookFingerprint.sha256(bytes));
        assertThat(result.rowCount()).isEqualTo(21);
        assertThat(result.industryCount()).isEqualTo(2);
        assertThat(result.candidateCount()).isEqualTo(20);
        assertThat(result.autoMappedCount()).isEqualTo(1);
        assertThat(result.requiresActivityDetailCount()).isEqualTo(1);
        var multiple = result.mappings().stream().filter(value -> value.code().equals("01110")).findFirst().orElseThrow();
        assertThat(multiple.candidates()).hasSize(19);
        assertThat(multiple.mappedCode()).isNull();
        assertThat(multiple.status()).isEqualTo("REQUIRES_ACTIVITY_DETAIL");
        verifyNoInteractions(apply);
    }

    @Test
    void 동일_활성파일_재요청도_성공으로_응답하고_기존_버전이름을_존중한다() throws Exception {
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(2, false, false);
        String sha = CompanyWorkbookFingerprint.sha256(bytes);
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110", "35119"));
        when(apply.applyMapping(any(), eq(sha), eq("요청 이름"), eq("input.xlsx"), eq(7L)))
                .thenReturn(new CompanyWorkbookApplyResult(false, Map.of("INDUSTRY_MAPPING", 4L), Map.of()));
        when(repository.mappingVersion(4)).thenReturn(Optional.of(version(4, "기존 이름", sha)));

        var result = service.upload(admin, new ByteArrayInputStream(bytes), "C:\\private\\input.xlsx", bytes.length, "요청 이름", true);

        assertThat(result.valid()).isTrue();
        assertThat(result.applied()).isTrue();
        assertThat(result.versionId()).isEqualTo(4);
        assertThat(result.label()).isEqualTo("기존 이름");
        verify(apply).applyMapping(any(), eq(sha), eq("요청 이름"), eq("input.xlsx"), eq(7L));
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "wrong.csv", "empty.xlsx", "oversized.xlsx", "control\n.xlsx"})
    void 파일_메타데이터가_잘못되면_파서와_DB를_호출하지_않는다(String input) {
        var reader = mock(CompanyIndustryMappingReader.class);
        var target = new AdminIndustryMappingService(reader, apply, repository);
        String name = input.equals("missing") ? null : input;
        long size = input.equals("empty.xlsx") ? 0 : input.equals("oversized.xlsx") ? 10L * 1024 * 1024 + 1 : 1;

        assertInvalid(() -> target.upload(admin, new ByteArrayInputStream(new byte[]{1}), name, size, null, true));

        verifyNoInteractions(reader, repository, apply);
    }

    @Test
    void 선언보다_큰_실제바이트와_비어있는_입력도_거절한다() {
        var reader = mock(CompanyIndustryMappingReader.class);
        var target = new AdminIndustryMappingService(reader, apply, repository);
        assertInvalid(() -> target.upload(admin, new ByteArrayInputStream(new byte[AdminIndustryMappingService.MAX_BYTES + 1]),
                "input.xlsx", 1, null, true));
        assertInvalid(() -> target.upload(admin, new ByteArrayInputStream(new byte[0]), "input.xlsx", 1, null, true));
        verifyNoInteractions(reader, repository, apply);
    }

    @Test
    void 읽기와_파서의_예외는_원본값과_원인을_노출하지_않는다() {
        InputStream broken = new InputStream() {
            @Override public int read() throws IOException { throw new IOException("출력금지_원본경로"); }
        };
        assertInvalid(() -> service.upload(admin, broken, "input.xlsx", 1, null, true));
        assertInvalid(() -> service.upload(admin, new ByteArrayInputStream(new byte[]{1}), "input.xlsx", 1, null, true));
        verifyNoInteractions(repository, apply);
    }

    @Test
    void 후보_상태가_틀리면_안전한_오류를_돌려주고_적용하지_않는다() throws Exception {
        var rows = CompanyIndustryMappingFixtures.rows(2, false, false);
        var first = rows.get(0);
        rows.set(0, new CompanyIndustryMappingFixtures.MappingRow(first.ksic(), first.isic4(), first.isic5(), first.title(), false));
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(rows);

        var result = service.upload(admin, new ByteArrayInputStream(bytes), "input.xlsx", bytes.length, null, true);

        assertThat(result.valid()).isFalse();
        assertThat(result.applied()).isFalse();
        assertThat(result.errors()).allMatch(error -> error.matches("행=\\d+ 열=\\d+ 종류=[A-Z_]+"));
        verifyNoInteractions(repository, apply);
    }

    @Test
    void 현재_KSIC_집합과_다르면_미리보기_오류로_남기고_적용하지_않는다() throws Exception {
        byte[] bytes = CompanyIndustryMappingFixtures.mapping(2, false, false);
        when(repository.mappingIndustryCodes()).thenReturn(Set.of("01110"));
        var result = service.upload(admin, new ByteArrayInputStream(bytes), "input.xlsx", bytes.length, null, true);
        assertThat(result.valid()).isFalse();
        assertThat(result.errors()).hasSize(1);
        verifyNoInteractions(apply);
    }

    @Test
    void 관리자가_아니면_파일_읽기와_조회와_활성화를_모두_거절한다() {
        var corp = new Actor(8, MemberRole.CORP, 3L);
        for (Runnable action : List.<Runnable>of(
                () -> service.upload(corp, null, null, 0, null, true),
                () -> service.versions(corp), () -> service.activate(corp, 4))) {
            assertThatThrownBy(action::run).isInstanceOfSatisfying(CustomException.class,
                    error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.FORBIDDEN));
        }
        verifyNoInteractions(repository, apply);
    }

    @Test
    void 저장소_예외는_원본_값_없이_503으로_바꾸고_의미있는_404는_유지한다() {
        when(repository.mappingVersions()).thenThrow(new IllegalStateException("출력금지_SQL원본"));
        assertThatThrownBy(() -> service.versions(admin)).isInstanceOfSatisfying(CustomException.class, error -> {
            assertThat(error.getErrorCode()).isEqualTo(ErrorCode.SERVICE_UNAVAILABLE);
            assertThat(error).hasNoCause().hasMessageNotContaining("출력금지");
        });
        when(apply.activateMapping(9)).thenThrow(new CustomException(ErrorCode.INDUSTRY_MAPPING_NOT_FOUND));
        assertThatThrownBy(() -> service.activate(admin, 9)).isInstanceOfSatisfying(CustomException.class,
                error -> assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INDUSTRY_MAPPING_NOT_FOUND));
    }

    private static IndustryMappingVersion version(long id, String label, String sha) {
        return new IndustryMappingVersion(id, label, "input.xlsx", sha, Instant.EPOCH, true, Map.of(), 3, 2, 3, 1, 1, true);
    }

    private static void assertInvalid(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(CustomException.class, error -> {
            assertThat(error.getErrorCode()).isEqualTo(ErrorCode.INDUSTRY_MAPPING_INVALID);
            assertThat(error).hasNoCause().hasMessageNotContaining("출력금지");
        });
    }
}
