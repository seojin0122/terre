package kr.terre.renewal.report;

import static org.assertj.core.api.Assertions.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class ExportMapImageTest {
    @Test void acceptsActualPngAndRejectsExternalOrNonImageData()throws Exception{
        var out=new ByteArrayOutputStream();ImageIO.write(new BufferedImage(2,2,BufferedImage.TYPE_INT_RGB),"png",out);
        String bytes=Base64.getEncoder().encodeToString(out.toByteArray());
        assertThat(ExportMapImage.accept("data:image/png;base64,"+bytes)).isEqualTo(bytes);
        assertThat(ExportMapImage.accept("https://example.invalid/map.png")).isNull();
        assertThat(ExportMapImage.accept("data:image/png;base64,"+Base64.getEncoder().encodeToString("not image".getBytes()))).isNull();
        assertThat(ExportMapImage.accept("data:image/svg+xml;base64,"+bytes)).isNull();
        assertThat(ExportMapImage.accept("data:image/png;base64,"+"A".repeat(12_000_000))).isNull();
    }
}
