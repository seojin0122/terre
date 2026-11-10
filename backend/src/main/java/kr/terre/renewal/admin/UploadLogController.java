package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.UploadLogRow;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 업로드 현황(기능명세 35행, 관리자만): 컨설턴트 · 관리자가 올린 파일과 저장 여부 */
@RestController
public class UploadLogController {

    /** 화면에 한 번에 보여 주는 줄 수 */
    static final int LIMIT = 500;

    private final UploadLog uploads;

    public UploadLogController(UploadLog uploads) {
        this.uploads = uploads;
    }

    @GetMapping("/api/v1/renewal/admin/uploads")
    public List<UploadLogRow> recent() {
        return uploads.recent(LIMIT);
    }
}
