package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.LayerRow;
import kr.terre.renewal.admin.dto.LayerUpdate;
import kr.terre.renewal.admin.dto.MapLayers;
import kr.terre.renewal.security.CurrentUser;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/** 지도 레이어: 공개 레이어 목록(로그인 사용자) · 레이어 설정(관리자만: /api/v1/renewal/admin/**) */
@RestController
public class LayerController {

    private final LayerService layers;
    private final CurrentUser current;

    public LayerController(LayerService layers, CurrentUser current) {
        this.layers = layers;
        this.current = current;
    }

    @GetMapping("/api/v1/renewal/admin/layers/preview")
    public MapLayers forMap() {
        return layers.forMap();
    }

    @GetMapping("/api/v1/renewal/admin/layers")
    public List<LayerRow> all() {
        return layers.all();
    }

    @PutMapping("/api/v1/renewal/admin/layers/{code}")
    public LayerRow update(@PathVariable String code, @RequestBody LayerUpdate req) {
        return layers.update(code, req);
    }

    /** 새 레이어(GeoJSON). 처음에는 공개 전으로 만든다 */
    @PostMapping(value = "/api/v1/renewal/admin/layers", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public LayerRow create(@RequestParam("file") MultipartFile file, @RequestParam String name,
                           @RequestParam(required = false) String color,
                           @RequestParam(defaultValue = "true") boolean sensitiveArea,
                           @RequestParam(required = false) String sensitiveType,
                           @RequestParam(required = false) String source,
                           @RequestParam(required = false) String refDate,
                           @RequestParam(required = false) String nameField) throws IOException {
        return layers.create(current.actor(), file.getBytes(), file.getOriginalFilename(), name, color, sensitiveArea, sensitiveType,
                source, refDate, nameField);
    }

    /** 레이어 도형을 새 파일로 바꾸기 */
    @PostMapping(value = "/api/v1/renewal/admin/layers/{code}/file", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public LayerRow replace(@PathVariable String code, @RequestParam("file") MultipartFile file,
                            @RequestParam(required = false) String nameField) throws IOException {
        return layers.replace(current.actor(), code, file.getBytes(), file.getOriginalFilename(), nameField);
    }

    @DeleteMapping("/api/v1/renewal/admin/layers/{code}")
    public ResponseEntity<Void> delete(@PathVariable String code) {
        layers.delete(code);
        return ResponseEntity.noContent().build();
    }
}
