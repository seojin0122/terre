package kr.terre.domain.evidence.model;

import java.time.OffsetDateTime;
import java.util.Optional;
import kr.terre.global.storage.AttachmentStore;

/** 근거 첨부 파일(upload) 표 저장소 포트. 파일 자체는 AttachmentStore 가 맡는다. */
public interface UploadRepository {

	/** 첨부 파일이 그 기업 것인지. 없는 번호이거나 다른 기업 것이면 false 다. */
	boolean belongsTo(long uploadId, long orgId);

	/** 번호로 첨부 파일 한 줄을 찾는다. 없으면 빈 Optional 이다. */
	Optional<StoredUpload> find(long uploadId);

	/** 첨부 파일 한 줄을 넣고, 매겨진 번호와 올린 시각을 돌려준다. */
	Saved insert(long orgId, String fileName, String mime, long sizeBytes, String storagePath, long uploadedBy,
			String sha256);

	/** 넣은 첨부 파일의 번호와 올린 시각 */
	record Saved(long id, OffsetDateTime uploadedAt) {
	}

	/**
	 * 저장된 첨부 파일 한 줄(권한 확인 · 내려받기에 쓰는 값).
	 *
	 * @param orgId       올린 기업
	 * @param fileName    원래 파일 이름
	 * @param mime        파일 형식
	 * @param storagePath 서버 안의 저장 위치. 응답으로 내보내지 않는다
	 */
	record StoredUpload(long id, long orgId, String fileName, String mime, String storagePath) {
	}
}
