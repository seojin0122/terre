package kr.terre.domain.species.model;

import java.util.Optional;

/** 권한 확인을 마친 후보의 첨부를 업로드 저장소 안에서만 읽는다. */
public interface CandidateDocumentStore {
    Optional<Document> read(String relativePath);
    record Document(byte[] content, String extension) {}
}
