package kr.terre.domain.report.model;

import static org.assertj.core.api.Assertions.*;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ReportSnapshotSourceTest {
    @Test void existingCorporateCollectorKeepsItsContractWithoutImplementingScopedCapture(){
        var calls=new AtomicInteger();
        Map<String,Object> frozen=Map.of("scope","old corporate snapshot");
        var viewer=new ReportSnapshotSource.Viewer(1,"CORP",2L);
        ReportSnapshotSource oldCollector=(org,framework,mapSite,actualViewer)->{
            calls.incrementAndGet();assertThat(org).isEqualTo(2);assertThat(framework).isEqualTo("TNFD");
            assertThat(mapSite).isEqualTo(3);assertThat(actualViewer).isSameAs(viewer);return frozen;
        };
        assertThat(oldCollector.captureScoped(2,"TNFD",3L,viewer,null)).isSameAs(frozen);
        assertThat(calls).hasValue(1);
    }
    @Test void unsupportedSiteScopeDoesNotReadTheWholeCompanyAsAFallback(){
        var calls=new AtomicInteger();
        ReportSnapshotSource oldCollector=(org,framework,mapSite,viewer)->{calls.incrementAndGet();return Map.of();};
        assertThatThrownBy(()->oldCollector.captureScoped(2,"TNFD",3L,new ReportSnapshotSource.Viewer(1,"CORP",2L),3L))
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(calls).hasValue(0);
    }
}
