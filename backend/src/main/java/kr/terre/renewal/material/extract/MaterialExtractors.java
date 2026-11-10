package kr.terre.renewal.material.extract;

import org.springframework.stereotype.Component;

import java.nio.file.Path;

/** 자료 종류에 맞는 Excel 읽기를 고른다 */
@Component("renewalMaterialExtractors")
public class MaterialExtractors {

    private final IbatWorkbookReader ibat;
    private final BrfWorkbookReader brf;

    public MaterialExtractors(IbatWorkbookReader ibat, BrfWorkbookReader brf) {
        this.ibat = ibat;
        this.brf = brf;
    }

    public Extraction read(String kind, Path file) throws ExtractionFailed {
        return switch (kind) {
            case "IBAT" -> ibat.read(file);
            case "WWF_BRF" -> brf.read(file);
            default -> throw new ExtractionFailed("이 자료는 자동으로 읽지 않습니다");
        };
    }
}
