package kr.terre.domain.species.model;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class SpeciesCardPolicyTest {
    @Test
    void 검증된_출처와_허용_라이선스가_모두_있어야_사진을_반환한다() {
        var policy = SpeciesCardPolicy.read(null, null);
        assertThat(policy.display(card("https://images.example/a.jpg", "작가 · CC BY-SA 4.0 · 위키미디어 공용",
                "https://example.org/source")).fields()).containsEntry("photoUrl", "https://images.example/a.jpg");
        for (String license : new String[]{null, "작가", "작가 · CC BY-NC 4.0 · 출처", "작가 · all rights reserved"}) {
            assertThat(policy.display(card("https://images.example/a.jpg", license, "https://example.org/source"))
                    .fields()).containsEntry("photoUrl", null).containsEntry("photoCredit", null).containsEntry("photoPage", null);
        }
    }

    @Test
    void 촬영자가_비었거나_라이선스만_있으면_사진_출처_전체를_숨긴다() {
        var policy = SpeciesCardPolicy.read(null, null);
        for (String credit : new String[]{" · CC BY 4.0 · 위키미디어 공용", "   · CC BY 4.0 · 출처",
                "\t · CC BY 4.0 · 출처", "\u00a0 · CC BY 4.0 · 출처", "CC BY 4.0", "CC BY 4.0 · 위키미디어 공용"}) {
            assertThat(policy.display(card("https://images.example/a.jpg", credit, "https://example.org/source")).fields())
                    .containsEntry("photoUrl", null).containsEntry("photoCredit", null).containsEntry("photoPage", null);
        }
        assertThat(policy.display(card("https://images.example/a.jpg", "작가 A · 작가 B · CC BY 4.0 · 출처",
                "https://example.org/source")).fields()).containsEntry("photoUrl", "https://images.example/a.jpg");
    }

    @Test
    void 불완전한_주소나_출처를_숨긴_설정은_사진도_숨긴다() {
        for (String url : new String[]{null, "http://images.example/a.jpg", "javascript:alert(1)", "https://user:pass@example.org/a"}) {
            assertThat(SpeciesCardPolicy.read(null, null).display(card(url, "작가 · CC0 1.0", "https://example.org/source"))
                    .fields()).containsEntry("photoUrl", null);
        }
        var hiddenCredit = SpeciesCardPolicy.read("ktsn,photoUrl", "true");
        assertThat(hiddenCredit.display(card("https://images.example/a.jpg", "작가 · CC0", "https://example.org/source"))
                .fields()).containsOnlyKeys("ktsn", "photoUrl").containsEntry("photoUrl", null);
    }

    @Test
    void 알_수_없는_설정은_전체_컬럼_노출로_되돌리지_않는다() {
        assertThat(SpeciesCardPolicy.read("ktsn,geom", "true").fields()).isEmpty();
        assertThat(SpeciesCardPolicy.read("ktsn", "yes").status()).isEqualTo(SpeciesCardPolicy.Status.INVALID);
        assertThat(SpeciesCardPolicy.read("", "true").fields()).isEmpty();
        var basic = SpeciesCardPolicy.read("ktsn,koreanName,scientificName,taxonGroup", "false");
        assertThat(basic.freeAccess()).isFalse();
        assertThat(basic.display(card(null, null, null)).fields())
                .containsOnlyKeys("ktsn", "koreanName", "scientificName", "taxonGroup");
    }

    private RegionSpecies.Card card(String url, String credit, String page) {
        return new RegionSpecies.Card("1001", "가상종", "Test species", "BIRD", "I", url, credit, page);
    }
}
