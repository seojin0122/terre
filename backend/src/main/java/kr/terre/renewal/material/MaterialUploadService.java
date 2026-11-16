package kr.terre.renewal.material;

import kr.terre.renewal.RenewalProperties;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.material.UploadRules;
import kr.terre.renewal.security.Actor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardOpenOption;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 큰 원본을 나눠 받는다. 사후환경영향조사는 파일 하나가 수백 MB 라 전체 요청 한도(30MB)로는 받지 못하고, 한도를 통째로 올리면 다른 첨부까지 영향을 받는다.
 * 조각은 16MB 고정이라 기존 프록시 한도(32MB) 안에서 오간다. 파일 하나 · 기업별 전체 크기는 설정으로 제한하고 디스크 여유도 확인한다.
 * 저장 위치는 기존 첨부와 다른 폴더다. 근거 첨부 경로(/uploads)로는 이 파일을 열 수 없다.
 */
@Service("renewalMaterialUploadService")
public class MaterialUploadService {

    private static final Logger log = LoggerFactory.getLogger(MaterialUploadService.class);
    public static final int CHUNK_BYTES = 16 * 1024 * 1024;
    private static final Set<String> EXTENSIONS = Set.of("pdf", "xlsx", "docx", "doc", "jpg", "jpeg", "png");
    /** 저장 뒤에도 남겨 둘 디스크 여유 */
    private static final long DISK_MARGIN_BYTES = 1L << 30;
    /** 등록에 쓰지 않은 조각과 파일을 지우기까지의 시간 */
    private static final String EXPIRY = "24 hours";

    public record UploadStart(String token, int chunkBytes, int totalChunks, long maxFileBytes) {
    }

    public record UploadProgress(int nextChunk, int totalChunks) {
    }

    /** 이어 올리기: 어디까지 받았는지 */
    public record UploadStatus(int nextChunk, int totalChunks, int chunkBytes, String status) {
    }

    public record UploadDone(String token, String fileName, long sizeBytes, String sha256) {
    }

    record Session(UUID token, long orgId, String fileName, String extension, long size, int chunkBytes, int nextChunk,
                   String tempPath, String storagePath, String sha256, String status) {
        int totalChunks() {
            return (int) ((size + chunkBytes - 1) / chunkBytes);
        }
    }

    private final JdbcTemplate db;
    private final kr.terre.global.storage.AttachmentStore store;
    private final TransactionTemplate completionTx;
    private final Path root;
    private final long maxFileBytes;
    private final long orgQuotaBytes;

    public MaterialUploadService(JdbcTemplate db, RenewalProperties props, kr.terre.global.storage.AttachmentStore store,
                                 PlatformTransactionManager transactions,
                                 @Value("${terre.material-max-file-mb:512}") long maxFileMb,
                                 @Value("${terre.material-org-quota-gb:20}") long orgQuotaGb) {
        this.db = db;
        this.store = store;
        this.completionTx = new TransactionTemplate(transactions);
        this.root = Paths.get(props.uploadDir()).toAbsolutePath().normalize().resolve("site-materials");
        this.maxFileBytes = maxFileMb * 1024 * 1024;
        this.orgQuotaBytes = orgQuotaGb * 1024 * 1024 * 1024;
    }

    public UploadStart start(Actor actor, String rawName, long size) throws IOException {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        String name = UploadRules.fileName(rawName);
        String ext = UploadRules.extension(name);
        if (name.length() > 300) throw new ApiException(HttpStatus.BAD_REQUEST, "파일 이름이 너무 깁니다");
        if (!EXTENSIONS.contains(ext)) throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "PDF · XLSX · DOC · DOCX · JPG · JPEG · PNG 파일만 올릴 수 있습니다");
        if (size <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "빈 파일은 올릴 수 없습니다");
        long limit = UploadRules.isOcrImage(UploadRules.TYPES.get(ext)) ? Math.min(maxFileBytes, UploadRules.MAX_BYTES) : maxFileBytes;
        if (size > limit) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MATERIAL_FILE_TOO_LARGE",
                    "파일 하나는 " + limit / 1024 / 1024 + "MiB 이하여야 합니다. 나눠진 파일이면 하나씩 올려 주세요");
        }
        removeExpired(actor.orgId());
        Long used = db.queryForObject("SELECT coalesce(sum(size_bytes), 0) FROM rnw_material_upload WHERE org_id = ?", Long.class, actor.orgId());
        if ((used == null ? 0 : used) + size > orgQuotaBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MATERIAL_QUOTA_EXCEEDED",
                    "이 기업이 올릴 수 있는 전체 크기(" + orgQuotaBytes / 1024 / 1024 / 1024 + "GB)를 넘습니다");
        }
        Files.createDirectories(root.resolve("tmp"));
        if (Files.getFileStore(root).getUsableSpace() < size + DISK_MARGIN_BYTES) {
            throw new ApiException(HttpStatus.INSUFFICIENT_STORAGE, "MATERIAL_DISK_FULL", "서버 저장 공간이 부족합니다. 관리자에게 알려 주세요");
        }
        UUID token = UUID.randomUUID();
        Path temp = root.resolve("tmp").resolve(token + ".part");
        db.update("""
                INSERT INTO rnw_material_upload(token, org_id, created_by, file_name, extension, size_bytes, chunk_bytes, temp_path)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)""", token, actor.orgId(), actor.userId(), name, ext, size, CHUNK_BYTES, temp.toString());
        int chunks = (int) ((size + CHUNK_BYTES - 1) / CHUNK_BYTES);
        return new UploadStart(token.toString(), CHUNK_BYTES, chunks, limit);
    }

    public UploadStatus status(Actor actor, UUID token) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        Session s = session(actor, token);
        return new UploadStatus(s.nextChunk(), s.totalChunks(), s.chunkBytes(), s.status());
    }

    /** 조각 하나를 제자리에 쓴다. 응답을 못 받아 같은 조각을 다시 보내도 결과가 같다 */
    @Transactional
    public UploadProgress chunk(Actor actor, UUID token, int index, InputStream body) throws IOException {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        Session s = session(actor, token, true);
        if (!"RECEIVING".equals(s.status())) throw new ApiException(HttpStatus.CONFLICT, "이미 끝난 업로드입니다");
        if (index < 0 || index >= s.totalChunks()) throw new ApiException(HttpStatus.BAD_REQUEST, "조각 번호가 맞지 않습니다");
        if (index > s.nextChunk()) throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_CHUNK_ORDER", "앞 조각부터 보내 주세요");
        // Once accepted, a chunk must stay identical through validation, hashing and storage.
        if (index < s.nextChunk()) return new UploadProgress(s.nextChunk(), s.totalChunks());
        long offset = (long) index * s.chunkBytes();
        long expected = Math.min(s.chunkBytes(), s.size() - offset);
        Path temp = Paths.get(s.tempPath());
        long got = 0;
        try (FileChannel channel = FileChannel.open(temp, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            channel.position(offset);
            byte[] buffer = new byte[64 * 1024];
            int read;
            while ((read = body.read(buffer)) > 0) {
                if (got + read > expected) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "조각이 약속한 크기보다 큽니다");
                ByteBuffer slice = ByteBuffer.wrap(buffer, 0, read);
                while (slice.hasRemaining()) channel.write(slice);
                got += read;
            }
        }
        if (got != expected) throw new ApiException(HttpStatus.BAD_REQUEST, "MATERIAL_CHUNK_SHORT", "조각이 끝까지 오지 않았습니다. 다시 보내 주세요");
        db.update("UPDATE rnw_material_upload SET next_chunk = greatest(next_chunk, ?), updated_at = now() WHERE token = ?", index + 1, token);
        return new UploadProgress(Math.max(s.nextChunk(), index + 1), s.totalChunks());
    }

    /** 조각을 다 받았으면 내용을 확인해 저장 위치로 옮긴다. 다시 불러도 결과가 같다 */
    public UploadDone complete(Actor actor, UUID token) throws IOException {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        Session s = session(actor, token);
        Path temp = Paths.get(s.tempPath());
        try {
            if (completed(s)) return done(s);
            if (s.nextChunk() < s.totalChunks()) throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_UPLOAD_INCOMPLETE", "아직 받지 못한 조각이 있습니다");
            if (!Files.exists(temp) || Files.size(temp) != s.size()) {
                Session current = session(actor, token);
                if (completed(current)) return done(current); // 먼저 끝난 요청이 임시 파일을 이미 치웠다.
                throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_UPLOAD_INCOMPLETE", "받은 크기가 약속한 크기와 다릅니다. 다시 올려 주세요");
            }
            byte[] head;
            try (InputStream in = Files.newInputStream(temp)) { head = in.readNBytes(8); }
            String mime = UploadRules.TYPES.get(s.extension());
            boolean image = UploadRules.isOcrImage(mime);
            boolean valid = image ? UploadRules.validImage(temp, mime)
                    : UploadRules.contentMatches(s.extension(), head, head.length);
            if (!valid) {
                Session current = session(actor, token);
                if (completed(current)) return done(current);
                discard(s);
                throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MATERIAL_FILE_MISMATCH", image
                        ? "이미지가 손상됐거나 형식 또는 해상도 한도가 맞지 않습니다" : "파일 내용이 확장자와 맞지 않습니다");
            }
            String sha = UploadRules.sha256(temp);
            kr.terre.global.storage.AttachmentStore.Stored saved = null;
            try (InputStream content = Files.newInputStream(temp)) { saved = store.save(s.orgId(), s.extension(), content); }
            catch (IOException | RuntimeException failure) {
                if (saved != null) removeCreatedCopy(saved.storagePath(), null, token);
                throw failure;
            }
            return publishCompletion(actor, s, saved, sha);
        } catch (IOException failure) {
            // 같은 토큰의 다른 완료 요청이 원본을 확정했다면, 사라진 임시 파일 때문에 실패시키지 않는다.
            Session current = session(actor, token);
            if (completed(current)) return done(current);
            throw failure;
        } finally {
            // 이 요청의 스트림을 먼저 닫는다. Windows에서 다른 요청이 열고 있으면 마지막 요청이 다시 정리한다.
            removeTempWhenFinal(s);
        }
    }

    private static boolean completed(Session s) { return "COMPLETED".equals(s.status()) || "USED".equals(s.status()); }
    private static UploadDone done(Session s) { return new UploadDone(s.token().toString(), s.fileName(), s.size(), s.sha256()); }

    private static class Publication { boolean synchronizedCleanup; boolean published; String retainedKey; }

    /** 파일 복사 중에는 행을 점유하지 않고, 저장 위치를 확정하는 순간에만 상태를 경쟁한다. */
    private UploadDone publishCompletion(Actor actor, Session snapshot, kr.terre.global.storage.AttachmentStore.Stored saved, String sha) {
        Publication result = new Publication();
        try {
            return completionTx.execute(status -> {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override public void afterCompletion(int outcome) {
                        if (outcome == STATUS_UNKNOWN) {
                            log.warn("업로드 완료의 커밋 결과를 확인할 수 없음 token={}", snapshot.token());
                        } else if (outcome != STATUS_COMMITTED || !result.published) {
                            removeCreatedCopy(saved.storagePath(), result.retainedKey, snapshot.token());
                        }
                    }
                });
                result.synchronizedCleanup = true;
                int changed = db.update("""
                        UPDATE rnw_material_upload SET status = 'COMPLETED', storage_path = ?, sha256 = ?, updated_at = now()
                        WHERE token = ? AND org_id = ? AND status = 'RECEIVING'""",
                        saved.storagePath(), sha, snapshot.token(), snapshot.orgId());
                if (changed == 1) {
                    result.published = true;
                    log.info("사업장 자료 파일 수신 기업={} 크기={}", snapshot.orgId(), snapshot.size());
                    return new UploadDone(snapshot.token().toString(), snapshot.fileName(), snapshot.size(), sha);
                }
                Session current = session(actor, snapshot.token());
                result.retainedKey = current.storagePath();
                if (completed(current)) return done(current);
                throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_UPLOAD_NOT_READY", "업로드 상태가 바뀌었습니다. 다시 확인해 주세요");
            });
        } catch (RuntimeException | Error failure) {
            // 트랜잭션 시작 전에 실패했다면 어떤 행에도 연결되지 않은 새 복사본만 정리한다.
            if (!result.synchronizedCleanup) removeCreatedCopy(saved.storagePath(), null, snapshot.token());
            throw failure;
        }
    }

    private void removeCreatedCopy(String createdKey, String retainedKey, UUID token) {
        if (createdKey.equals(retainedKey)) return;
        try { store.delete(createdKey); }
        catch (RuntimeException failure) { log.warn("확정하지 못한 업로드 복사본을 지우지 못함 token={}", token, failure); }
    }

    private void removeTempWhenFinal(Session snapshot) {
        Runnable cleanup = () -> {
            try {
                List<String> states = db.queryForList("SELECT status FROM rnw_material_upload WHERE token = ? AND org_id = ?",
                        String.class, snapshot.token(), snapshot.orgId());
                if (!states.isEmpty() && "RECEIVING".equals(states.get(0))) return;
                Files.deleteIfExists(Paths.get(snapshot.tempPath()));
            } catch (IOException | RuntimeException failure) {
                log.warn("완료한 업로드의 임시 파일을 지우지 못함 token={}", snapshot.token(), failure);
            }
        };
        if (TransactionSynchronizationManager.isActualTransactionActive() && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCompletion(int outcome) { if (outcome != STATUS_UNKNOWN) cleanup.run(); }
            });
        } else cleanup.run();
    }

    public void cancel(Actor actor, UUID token) throws IOException {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        List<DiscardedFile> removed = deleteUnused(token, actor.orgId());
        if (removed.isEmpty()) {
            // 삭제 조건은 등록 트랜잭션의 행 잠금 뒤에 다시 평가된다. USED 파일은 결코 지우지 않는다.
            session(actor, token); // 다른 기업의 토큰과 이미 사라진 토큰은 기존처럼 404.
            throw new ApiException(HttpStatus.CONFLICT, "자료에 등록된 파일은 취소할 수 없습니다");
        }
        removeAfterCommit(removed);
    }

    private Session session(Actor actor, UUID token) {
        return session(actor, token, false);
    }

    private Session session(Actor actor, UUID token, boolean lock) {
        List<Session> found = db.query("""
                SELECT token, org_id, file_name, extension, size_bytes, chunk_bytes, next_chunk, temp_path, storage_path, sha256, status
                FROM rnw_material_upload WHERE token = ? AND org_id = ?""" + (lock ? " FOR UPDATE" : ""),
                (rs, i) -> new Session(rs.getObject("token", UUID.class), rs.getLong("org_id"), rs.getString("file_name"), rs.getString("extension"),
                        rs.getLong("size_bytes"), rs.getInt("chunk_bytes"), rs.getInt("next_chunk"), rs.getString("temp_path"),
                        rs.getString("storage_path"), rs.getString("sha256"), rs.getString("status")), token, actor.orgId());
        if (found.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "업로드를 찾을 수 없습니다");
        return found.get(0);
    }

    private void discard(Session s) throws IOException {
        removeAfterCommit(deleteUnused(s.token(), s.orgId()));
    }

    private record DiscardedFile(UUID token, String tempPath, String storagePath) {}

    /** 조회한 옛 상태로 파일을 지우지 않는다. 등록의 FOR UPDATE와 같은 행에서 삭제 권한을 결정한다. */
    private List<DiscardedFile> deleteUnused(UUID token, long orgId) {
        return db.query("""
                DELETE FROM rnw_material_upload
                WHERE token = ? AND org_id = ? AND status <> 'USED'
                RETURNING token, temp_path, storage_path""", MaterialUploadService::discardedFile, token, orgId);
    }

    private static DiscardedFile discardedFile(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        return new DiscardedFile(rs.getObject("token", UUID.class), rs.getString("temp_path"), rs.getString("storage_path"));
    }

    /** 행 삭제가 커밋된 뒤에만 원본을 정리한다. 상위 트랜잭션이 롤백되면 파일도 그대로 남는다. */
    private void removeAfterCommit(List<DiscardedFile> files) {
        if (files.isEmpty()) return;
        Runnable cleanup = () -> {
            for (DiscardedFile file : files) {
                try { Files.deleteIfExists(Paths.get(file.tempPath())); }
                catch (IOException | RuntimeException e) { log.warn("취소한 업로드의 임시 파일을 지우지 못함 token={}", file.token(), e); }
                if (file.storagePath() != null) {
                    try { store.delete(file.storagePath()); }
                    catch (RuntimeException e) { log.warn("취소한 업로드의 원본을 지우지 못함 token={}", file.token(), e); }
                }
            }
        };
        if (TransactionSynchronizationManager.isActualTransactionActive()
                && TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { cleanup.run(); }
            });
        } else {
            // 독립 SQL 호출은 JdbcTemplate이 반환될 때 이미 자동 커밋됐다.
            cleanup.run();
        }
    }

    /** 등록하지 않고 하루가 지난 조각과 파일을 치운다. 등록에 쓴 파일(USED)은 건드리지 않는다 */
    private void removeExpired(long orgId) throws IOException {
        List<DiscardedFile> old = db.query("""
                DELETE FROM rnw_material_upload
                WHERE org_id = ? AND status <> 'USED' AND updated_at < now() - cast(? AS interval)
                RETURNING token, temp_path, storage_path""", MaterialUploadService::discardedFile, orgId, EXPIRY);
        removeAfterCommit(old);
    }
}
