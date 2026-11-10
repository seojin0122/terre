package kr.terre.renewal.material;

import kr.terre.renewal.material.MaterialViews.MaterialSummary;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** 관리자: 사후환경영향조사 목록만 읽는다. IBAT · WWF BRF 는 이용 범위를 확인하기 전이라 보이지 않는다 */
@RestController("renewalAdminMaterialController")
public class AdminMaterialController {

    private final MaterialService materials;
    private final kr.terre.renewal.security.CurrentUser current;

    public AdminMaterialController(MaterialService materials, kr.terre.renewal.security.CurrentUser current) {
        this.current = current;
        this.materials = materials;
    }

    @GetMapping("/api/v1/renewal/admin/site-materials")
    public List<MaterialSummary> list() {
        if (!"ADMIN".equals(current.actor().role())) throw new kr.terre.renewal.common.ApiException(org.springframework.http.HttpStatus.FORBIDDEN, "관리자만 조회할 수 있습니다");
        return materials.listForAdmin(current.actor());
    }
}
