package kr.terre.renewal.material;

import kr.terre.renewal.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DocumentTitleTest {
    @Test void emptyTitleFallsBackToFileName() {
        assertEquals("2025_지속가능경영보고서.pdf", MaterialService.documentTitle(null, "2025_지속가능경영보고서.pdf"));
        assertEquals("2025_지속가능경영보고서.pdf", MaterialService.documentTitle("   ", " 2025_지속가능경영보고서.pdf "));
    }

    @Test void typedTitleIsTrimmedAndSpacesCollapsed() {
        assertEquals("2025 지속가능경영보고서 환경편", MaterialService.documentTitle("  2025   지속가능경영보고서\t환경편 ", "a.pdf"));
    }

    @Test void tooLongOrUnnameableTitleIsRejected() {
        assertThrows(ApiException.class, () -> MaterialService.documentTitle("가".repeat(MaterialService.TITLE_MAX + 1), "a.pdf"));
        assertThrows(ApiException.class, () -> MaterialService.documentTitle(" ", null));
    }
}
