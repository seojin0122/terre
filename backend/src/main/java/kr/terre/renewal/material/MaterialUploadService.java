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

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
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
    private static final Set<String> EXTENSIONS = Set.of("pdf", "xlsx", "docx", "doc");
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
    private final Path root;
    private final long maxFileBytes;
    private final long orgQuotaBytes;

    public MaterialUploadService(JdbcTemplate db, RenewalProperties props, kr.terre.global.storage.AttachmentStore store,
                                 @Value("${terre.material-max-file-mb:512}") long maxFileMb,
                                 @Value("${terre.material-org-quota-gb:20}") long orgQuotaGb) {
        this.db = db;
        this.store = store;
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
        if (!EXTENSIONS.contains(ext)) throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "PDF · XLSX · DOC · DOCX 파일만 올릴 수 있습니다");
        if (size <= 0) throw new ApiException(HttpStatus.BAD_REQUEST, "빈 파일은 올릴 수 없습니다");
        if (size > maxFileBytes) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "MATERIAL_FILE_TOO_LARGE",
                    "파일 하나는 " + maxFileBytes / 1024 / 1024 + "MB 이하여야 합니다. 나눠진 파일이면 하나씩 올려 주세요");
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
        return new UploadStart(token.toString(), CHUNK_BYTES, chunks, maxFileBytes);
    }

    public UploadStatus status(Actor actor, UUID token) {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        Session s = session(actor, token);
        return new UploadStatus(s.nextChunk(), s.totalChunks(), s.chunkBytes(), s.status());
    }

    /** 조각 하나를 제자리에 쓴다. 응답을 못 받아 같은 조각을 다시 보내도 결과가 같다 */
    public UploadProgress chunk(Actor actor, UUID token, int index, InputStream body) throws IOException {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        Session s = session(actor, token);
        if (!"RECEIVING".equals(s.status())) throw new ApiException(HttpStatus.CONFLICT, "이미 끝난 업로드입니다");
        if (index < 0 || index >= s.totalChunks()) throw new ApiException(HttpStatus.BAD_REQUEST, "조각 번호가 맞지 않습니다");
        if (index > s.nextChunk()) throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_CHUNK_ORDER", "앞 조각부터 보내 주세요");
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
        if ("COMPLETED".equals(s.status()) || "USED".equals(s.status())) {
            return new UploadDone(token.toString(), s.fileName(), s.size(), s.sha256());
        }
        if (s.nextChunk() < s.totalChunks()) throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_UPLOAD_INCOMPLETE", "아직 받지 못한 조각이 있습니다");
        Path temp = Paths.get(s.tempPath());
        if (!Files.exists(temp) || Files.size(temp) != s.size()) {
            throw new ApiException(HttpStatus.CONFLICT, "MATERIAL_UPLOAD_INCOMPLETE", "받은 크기가 약속한 크기와 다릅니다. 다시 올려 주세요");
        }
        byte[] head;
        try (InputStream in = Files.newInputStream(temp)) {
            head = in.readNBytes(8);
        }
        if (!UploadRules.contentMatches(s.extension(), head, head.length)) {
            discard(s);
            throw new ApiException(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "MATERIAL_FILE_MISMATCH", "파일 내용이 확장자와 맞지 않습니다");
        }
        String sha = UploadRules.sha256(temp);
        kr.terre.global.storage.AttachmentStore.Stored saved;
        try (InputStream content = Files.newInputStream(temp)) { saved = store.save(s.orgId(), s.extension(), content); }
        db.update("UPDATE rnw_material_upload SET status = 'COMPLETED', storage_path = ?, sha256 = ?, updated_at = now() WHERE token = ?",
                saved.storagePath(), sha, token);
        Files.deleteIfExists(temp);
        // 파일 이름에 회사명이 있을 수 있어 남기지 않는다
        log.info("사업장 자료 파일 수신 기업={} 크기={}", s.orgId(), s.size());
        return new UploadDone(token.toString(), s.fileName(), s.size(), sha);
    }

    public void cancel(Actor actor, UUID token) throws IOException {
        MaterialAccess.rejectConsultant(actor);
        MaterialAccess.requireCorp(actor);
        Session s = session(actor, token);
        if ("USED".equals(s.status())) throw new ApiException(HttpStatus.CONFLICT, "자료에 등록된 파일은 취소할 수 없습니다");
        discard(s);
    }

    private Session session(Actor actor, UUID token) {
        List<Session> found = db.query("""
                SELECT token, org_id, file_name, extension, size_bytes, chunk_bytes, next_chunk, temp_path, storage_path, sha256, status
                FROM rnw_material_upload WHERE token = ? AND org_id = ?""",
                (rs, i) -> new Session(rs.getObject("token", UUID.class), rs.getLong("org_id"), rs.getString("file_name"), rs.getString("extension"),
                        rs.getLong("size_bytes"), rs.getInt("chunk_bytes"), rs.getInt("next_chunk"), rs.getString("temp_path"),
                        rs.getString("storage_path"), rs.getString("sha256"), rs.getString("status")), token, actor.orgId());
        if (found.isEmpty()) throw new ApiException(HttpStatus.NOT_FOUND, "업로드를 찾을 수 없습니다");
        return found.get(0);
    }

    private void discard(Session s) throws IOException {
        Files.deleteIfExists(Paths.get(s.tempPath()));
        if (s.storagePath() != null) store.delete(s.storagePath());
        db.update("DELETE FROM rnw_material_upload WHERE token = ?", s.token());
    }

    /** 등록하지 않고 하루가 지난 조각과 파일을 치운다. 등록에 쓴 파일(USED)은 건드리지 않는다 */
    private void removeExpired(long orgId) throws IOException {
        List<String[]> old = db.query("""
                SELECT token::text, temp_path, storage_path FROM rnw_material_upload
                WHERE org_id = ? AND status <> 'USED' AND updated_at < now() - cast(? AS interval)""",
                (rs, i) -> new String[]{rs.getString(1), rs.getString(2), rs.getString(3)}, orgId, EXPIRY);
        for (String[] row : old) {
            Files.deleteIfExists(Paths.get(row[1]));
            if (row[2] != null) store.delete(row[2]);
            db.update("DELETE FROM rnw_material_upload WHERE token = ?", UUID.fromString(row[0]));
        }
    }
}
