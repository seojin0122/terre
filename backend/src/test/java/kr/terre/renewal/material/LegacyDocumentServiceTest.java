package kr.terre.renewal.material;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.Optional;
import kr.terre.domain.evidence.application.MaterialAccessService;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class LegacyDocumentServiceTest {
    final LegacyMaterialBridge bridge = mock(LegacyMaterialBridge.class);
    final MaterialAccessService access = mock(MaterialAccessService.class);
    final LegacyDocumentService service = new LegacyDocumentService(bridge, access);
    final Actor corp = new Actor(10, "CORP", 3L, "PRO", "test@example.invalid", "담당자", false);

    @Test void readsOnlyRequestedMetadataAfterMaterialPolicyCheck() {
        var file = new LegacyMaterialBridge.LegacyUpload(7, "근거.pdf", "application/pdf", 20, "2026-11-11", 2);
        when(bridge.upload(3, 7)).thenReturn(Optional.of(file));
        assertThat(service.upload(corp, 7)).isSameAs(file);
        var order = inOrder(access, bridge);
        order.verify(access).checkUploadRead(corp.toNative(), 7);
        order.verify(bridge).upload(3, 7);
        verifyNoMoreInteractions(bridge);
    }

    @Test void anotherCompanyAndMissingUploadBothReturnNotFound() {
        when(bridge.upload(3, 7)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.upload(corp, 7)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.NOT_FOUND));
    }

    @Test void policyDeniedUploadDoesNotReadMetadata() {
        doThrow(new CustomException(ErrorCode.UPLOAD_NOT_FOUND)).when(access).checkUploadRead(corp.toNative(), 7);
        assertThatThrownBy(() -> service.upload(corp, 7)).isInstanceOf(CustomException.class);
        verifyNoInteractions(bridge);
    }

    @Test void consultantKeepsExistingLegacyPageRestriction() {
        var consultant = new Actor(11, "CONSULTANT", null, null, null, null, false);
        assertThatThrownBy(() -> service.upload(consultant, 7)).isInstanceOfSatisfying(ApiException.class,
                error -> assertThat(error.getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        verifyNoInteractions(access, bridge);
    }
}
