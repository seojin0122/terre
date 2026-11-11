package kr.terre.renewal.material;

import kr.terre.domain.evidence.application.MaterialAccessService;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/** 기존 첨부의 주소를 유지하면서 요청한 파일의 메타 정보만 읽는다. */
@Service
public class LegacyDocumentService {
    private final LegacyMaterialBridge bridge;
    private final MaterialAccessService access;

    public LegacyDocumentService(LegacyMaterialBridge bridge, MaterialAccessService access) {
        this.bridge = bridge;
        this.access = access;
    }

    public LegacyMaterialBridge.LegacyUpload upload(Actor actor, long id) {
        MaterialAccess.requireCorp(actor);
        access.checkUploadRead(actor.toNative(), id);
        return bridge.upload(actor.orgId(), id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "파일을 찾을 수 없습니다"));
    }
}
