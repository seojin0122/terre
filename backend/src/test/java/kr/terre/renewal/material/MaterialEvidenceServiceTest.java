package kr.terre.renewal.material;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.List;
import kr.terre.renewal.security.Actor;
import org.junit.jupiter.api.Test;

class MaterialEvidenceServiceTest {
    final MaterialEvidenceRepository repository = mock(MaterialEvidenceRepository.class);
    final MaterialEvidenceService service = new MaterialEvidenceService(repository);
    final Actor corp = actor("CORP", 3L);

    Actor actor(String role, Long org) { return new Actor(10, role, org, "PRO", null, null, false); }
    MaterialEvidenceRepository.StoredSource source(String kind) {
        return new MaterialEvidenceRepository.StoredSource(1, "CODE", "항목", "TNFD", null, null, 7, 11, kind, 2, 13, "12쪽");
    }

    @Test void reportSourceKeepsExactFileRevisionAndPage() {
        when(repository.sources(3, "TNFD", null)).thenReturn(List.of(source("DOCUMENT")));
        assertThat(service.sources(corp, 3, "TNFD", List.of())).containsExactly(
                new MaterialEvidenceService.Source(1, null, 7, 11, 13, 2, "12쪽"));
    }

    @Test void otherCompanyDoesNotReadSourceRows() {
        assertThat(service.sources(corp, 4, "TNFD", List.of())).isEmpty();
        verifyNoInteractions(repository);
    }

    @Test void consultantAndAdminKeepMaterialKindRestrictions() {
        when(repository.sources(3, "TNFD", null)).thenReturn(List.of(source("DOCUMENT"), source("IBAT")));
        assertThat(service.sources(actor("CONSULTANT", null), 3, "TNFD", List.of())).isEmpty();
        assertThat(service.sources(actor("ADMIN", null), 3, "TNFD", List.of())).hasSize(1);
    }

    @Test void materialLinksIncludeOriginalFileAndCommonScope() {
        var head = new MaterialRepository.MaterialHead(11, 3, 5, "DOCUMENT", 99L, false);
        when(repository.sources(3, null, 11L)).thenReturn(List.of(source("DOCUMENT")));
        assertThat(service.links(corp, head)).containsExactly(
                new MaterialViews.EvidenceLink(1, "CODE", "항목", "TNFD", null, null, 13, "12쪽"));
        assertThat(service.links(actor("CORP", 4L), head)).isEmpty();
    }
}
