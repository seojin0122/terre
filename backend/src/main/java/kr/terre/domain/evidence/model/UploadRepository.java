package kr.terre.domain.evidence.model;

import java.time.OffsetDateTime;

/** 근거 첨부 파일(upload) 표 저장소 포트. 파일 자체는 FileStore 가 맡는다. */
public interface UploadRepository {

	/** 첨부 파일이 그 기업 것인지. 없는 번호이거나 다른 기업 것이면 false 다. */
	boolean belongsTo(long uploadId, long orgId);

	/** 첨부 파일 한 줄을 넣고, 매겨진 번호와 올린 시각을 돌려준다. */
	Saved insert(long orgId, String fileName, String mime, long sizeBytes, String storagePath, long uploadedBy,
			String sha256);

	/** 넣은 첨부 파일의 번호와 올린 시각 */
	record Saved(long id, OffsetDateTime uploadedAt) {
	}
}
