package kr.terre.domain.evidence.infrastructure.repository;

import java.time.OffsetDateTime;
import java.util.Optional;
import kr.terre.domain.evidence.model.UploadRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** 근거 첨부 파일 표(upload) 저장소 포트의 SQL 구현(어댑터). */
@Repository
@RequiredArgsConstructor
class UploadRepositoryAdapter implements UploadRepository {

	private final JdbcTemplate jdbc;

	@Override
	public boolean belongsTo(long uploadId, long orgId) {
		Integer n = jdbc.queryForObject("select count(*) from upload where id = ? and org_id = ?", Integer.class,
				uploadId, orgId);
		return n != null && n > 0;
	}

	@Override
	public Optional<StoredUpload> find(long uploadId) {
		return jdbc.query("select id, org_id, file_name, mime, storage_path from upload where id = ?",
				(rs, i) -> new StoredUpload(rs.getLong("id"), rs.getLong("org_id"), rs.getString("file_name"),
						rs.getString("mime"), rs.getString("storage_path")),
				uploadId).stream().findFirst();
	}

	@Override
	public Saved insert(long orgId, String fileName, String mime, long sizeBytes, String storagePath, long uploadedBy,
			String sha256) {
		return jdbc.queryForObject("""
				insert into upload (org_id, file_name, mime, size_bytes, storage_path, uploaded_by, sha256, uploaded_at)
				values (?, ?, ?, ?, ?, ?, ?, now()) returning id, uploaded_at""",
				(rs, i) -> new Saved(rs.getLong("id"), rs.getObject("uploaded_at", OffsetDateTime.class)),
				orgId, fileName, mime, sizeBytes, storagePath, uploadedBy, sha256);
	}
}
