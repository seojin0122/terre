package kr.terre.domain.evidence.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import kr.terre.global.storage.AttachmentStore;
import kr.terre.domain.evidence.model.UploadFileType;
import kr.terre.domain.evidence.model.UploadRepository;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.InputStreamSource;
import org.springframework.dao.DataIntegrityViolationException;

/** 근거 파일 첨부의 권한 · 크기 · 형식 확인과, 표 저장이 실패하면 저장한 파일을 지우는지. */
@ExtendWith(MockitoExtension.class)
class UploadServiceTest {

	@Mock UploadRepository uploadRepository;
	@Mock AttachmentStore fileStore;
	@Mock MaterialAccessService materialAccess;
	@InjectMocks UploadService service;

	private final Actor corp = new Actor(10L, MemberRole.CORP, 3L);
	private final byte[] pdf = "%PDF-1.7 test".getBytes();

	private static InputStreamSource content(byte[] bytes) {
		return () -> new ByteArrayInputStream(bytes);
	}

	/** 저장소가 열어 준 로컬 파일 대역. 로컬 구현은 원본이라 close 가 아무것도 하지 않는다. */
	private static AttachmentStore.LocalCopy copy(Path path) {
		return new AttachmentStore.LocalCopy() {

			@Override
			public Path path() {
				return path;
			}

			@Override
			public void close() {
			}
		};
	}

	@Test
	void 기업_담당자가_올리면_기업_폴더에_저장하고_표에_원래_이름과_지문을_남긴다() throws Exception {
		when(fileStore.save(eq(3L), eq("pdf"), any())).thenReturn(new AttachmentStore.Stored("/up/3/a.pdf", "ab12", 13));
		when(uploadRepository.insert(3L, "근거.pdf", "application/pdf", 13, "/up/3/a.pdf", 10L, "ab12"))
				.thenReturn(new UploadRepository.Saved(7L, OffsetDateTime.parse("2026-11-01T10:00:00+09:00")));

		// 실행(When): 경로가 붙은 이름으로 올려도 이름만 남긴다
		UploadService.Uploaded up = service.upload(corp, "C:\\temp\\근거.pdf", pdf.length, content(pdf));

		assertThat(up.id()).isEqualTo(7L);
		assertThat(up.fileName()).isEqualTo("근거.pdf");
		assertThat(up.sizeBytes()).isEqualTo(13);
	}

	@Test
	void 기업_담당자가_아니면_403이고_빈_파일은_400_크기를_넘으면_413이다() {
		assertThatThrownBy(() -> service.upload(new Actor(20L, MemberRole.CONSULTANT, null), "a.pdf", 10, content(pdf)))
				.isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN);
		assertThatThrownBy(() -> service.upload(new Actor(40L, MemberRole.CORP, null), "a.pdf", 10, content(pdf)))
				.isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.FORBIDDEN);
		assertThatThrownBy(() -> service.upload(corp, "a.pdf", 0, content(new byte[0])))
				.isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.INVALID_REQUEST)
				.hasMessage("빈 파일은 올릴 수 없습니다.");
		assertThatThrownBy(() -> service.upload(corp, "a.pdf", UploadFileType.PDF_MAX_BYTES + 1, content(pdf)))
				.isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.UPLOAD_TOO_LARGE);
		verifyNoInteractions(fileStore, uploadRepository);
	}

	@Test
	void 받을_수_없는_형식이나_내용이_확장자와_다르면_415이고_저장하지_않는다() {
		assertThatThrownBy(() -> service.upload(corp, "a.exe", 10, content(pdf)))
				.isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.UPLOAD_TYPE_INVALID);
		assertThatThrownBy(() -> service.upload(corp, "a.pdf", 10, content("PK\3\4zip".getBytes())))
				.isInstanceOf(CustomException.class).hasFieldOrPropertyWithValue("errorCode", ErrorCode.UPLOAD_TYPE_INVALID)
				.hasMessage("파일 내용이 확장자와 맞지 않습니다.");
		verifyNoInteractions(fileStore, uploadRepository);
	}

	@Test
	void 표에_넣다가_실패하면_저장한_파일을_지우고_실패를_그대로_알린다() throws Exception {
		when(fileStore.save(eq(3L), eq("pdf"), any())).thenReturn(new AttachmentStore.Stored("/up/3/a.pdf", "ab12", 13));
		when(uploadRepository.insert(anyLong(), anyString(), anyString(), anyLong(), anyString(), anyLong(), anyString()))
				.thenThrow(new DataIntegrityViolationException("db down"));

		assertThatThrownBy(() -> service.upload(corp, "a.pdf", pdf.length, content(pdf)))
				.isInstanceOf(DataIntegrityViolationException.class);
		// 검증(Then): 표에 없는 파일이 디스크에 남지 않게 지운다
		verify(fileStore).delete("/up/3/a.pdf");
	}

	@Test
	void 같은_기업_담당자와_직원은_첨부_파일을_내려받는다() {
		// 준비(Given): 3번 기업이 올린 파일이 표와 디스크에 있다
		Path stored = Path.of("/up/3/a.pdf");
		when(uploadRepository.find(7L)).thenReturn(Optional.of(new UploadRepository.StoredUpload(7L, 3L, "근거.pdf",
				"application/pdf", "3/a.pdf")));
		when(fileStore.open("3/a.pdf")).thenReturn(Optional.of(copy(stored)));

		// 실행(When)+검증(Then): 같은 기업 담당자 · 컨설턴트 · 관리자 모두 원래 이름과 형식으로 받는다
		for (Actor actor : List.of(corp, new Actor(20L, MemberRole.CONSULTANT, null),
				new Actor(30L, MemberRole.ADMIN, null))) {
			UploadService.Download download = service.download(actor, 7L);
			assertThat(download.path()).isEqualTo(stored);
			assertThat(download.fileName()).isEqualTo("근거.pdf");
			assertThat(download.mime()).isEqualTo("application/pdf");
		}
	}

	@Test
	void 다른_기업_담당자와_소속_기업_없는_담당자에게는_파일이_있어도_404다() {
		// 준비(Given): 9번 기업이 올린 파일
		when(uploadRepository.find(7L)).thenReturn(Optional.of(new UploadRepository.StoredUpload(7L, 9L, "b.pdf",
				"application/pdf", "/up/9/b.pdf")));

		// 실행(When)+검증(Then): 3번 기업 담당자와 소속 기업 없는 담당자는 UPLOAD_NOT_FOUND 여야 한다
		for (Actor actor : List.of(corp, new Actor(40L, MemberRole.CORP, null))) {
			assertThatThrownBy(() -> service.download(actor, 7L))
					.isInstanceOf(CustomException.class)
					.hasFieldOrPropertyWithValue("errorCode", ErrorCode.UPLOAD_NOT_FOUND);
		}
		// 검증(Then): 권한이 없으면 디스크를 들여다보지 않는다
		verifyNoInteractions(fileStore);
	}

	@Test
	void 없는_번호나_디스크에서_사라진_파일은_404다() {
		when(uploadRepository.find(70L)).thenReturn(Optional.empty());
		when(uploadRepository.find(7L)).thenReturn(Optional.of(new UploadRepository.StoredUpload(7L, 3L, "a.pdf",
				"application/pdf", "3/a.pdf")));
		when(fileStore.open("3/a.pdf")).thenReturn(Optional.empty());

		assertThatThrownBy(() -> service.download(corp, 70L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.UPLOAD_NOT_FOUND);
		assertThatThrownBy(() -> service.download(corp, 7L))
				.isInstanceOf(CustomException.class)
				.hasFieldOrPropertyWithValue("errorCode", ErrorCode.UPLOAD_NOT_FOUND);
	}
}
