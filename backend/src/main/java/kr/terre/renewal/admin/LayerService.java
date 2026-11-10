package kr.terre.renewal.admin;

import kr.terre.renewal.admin.dto.LayerRow;
import kr.terre.renewal.admin.dto.LayerUpdate;
import kr.terre.renewal.admin.dto.MapLayers;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.Actor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;

/**
 * 레이어 설정(기능명세 33행). 관리자가 GeoJSON(20MB 이하)을 올리고 이름 · 표시 색 · 순서 · 기본 켜짐 · 공개 여부와
 * 민감지역 유형 · 출처 · 기준일을 정한다. 레이어 하나가 보호지역 종류 하나이고, 공개한 레이어만 지도 · 지역 요약 · 반경 집계 · 진단에 쓴다.
 * SHP 는 개발팀이 GeoJSON 으로 바꿔 올린다(기능명세 33행). 좌표계는 경위도(WGS84)만 받는다.
 */
@Service
public class LayerService {

    static final long MAX_BYTES = 20L * 1024 * 1024;
    /** 이름 칸을 정하지 않았을 때 차례로 찾는 속성 */
    static final List<String> NAME_KEYS = List.of("name", "NAME", "Name", "이름", "명칭", "지구명", "보호지역명");

    private final LayerRepository repo;
    private final UploadLog uploads;
    private final ObjectMapper json;

    public LayerService(LayerRepository repo, UploadLog uploads, ObjectMapper json) {
        this.repo = repo;
        this.uploads = uploads;
        this.json = json;
    }

    public List<LayerRow> all() {
        return repo.all();
    }

    public MapLayers forMap() {
        return new MapLayers(repo.revision(), repo.publicLayers());
    }

    @Transactional
    public LayerRow update(String code, LayerUpdate u) {
        repo.find(code).orElseThrow(LayerService::notFound);
        if (u.color() != null && !u.color().matches("#[0-9a-fA-F]{6}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "표시 색은 #RRGGBB 로 적어 주세요");
        }
        if (u.name() != null && u.name().isBlank()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "레이어 이름을 적어 주세요");
        }
        if (u.refDate() != null && !u.refDate().isEmpty() && !u.refDate().matches("\\d{4}-\\d{2}-\\d{2}")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "기준일은 2026-10-15 처럼 적어 주세요");
        }
        repo.update(code, u);
        return repo.find(code).orElseThrow();
    }

    /** 새 레이어 올리기 */
    @Transactional
    public LayerRow create(Actor a, byte[] file, String fileName, String name, String color, boolean sensitiveArea, String sensitiveType,
                           String source, String refDate, String nameField) {
        if (name == null || name.isBlank()) {
            throw fail(a, file, fileName, "레이어 이름을 적어 주세요");
        }
        String c = color == null || color.isBlank() ? "#1f9d61" : color;
        if (!c.matches("#[0-9a-fA-F]{6}")) {
            throw fail(a, file, fileName, "표시 색은 #RRGGBB 로 적어 주세요");
        }
        JsonNode features = features(a, file, fileName);
        String code = repo.nextCode();
        // 처음에는 공개하지 않는다: 관리자가 도형 · 속성을 확인한 뒤 공개로 바꾼다
        repo.insertLayer(code, name.trim(), c, repo.nextSort(), true, false, sensitiveArea, sensitiveType, source, refDate, fileName, a.userId());
        int n = load(a, file, fileName, code, features, name.trim(), source, refDate, nameField);
        uploads.record(UploadLog.LAYER_GEOJSON, fileName, file.length, a.userId(), null, true, n, "새 레이어 " + name.trim() + "(공개 전)");
        return repo.find(code).orElseThrow();
    }

    /** 레이어 도형을 새 파일로 바꾸기(속성은 그대로) */
    @Transactional
    public LayerRow replace(Actor a, String code, byte[] file, String fileName, String nameField) {
        LayerRow layer = repo.find(code).orElseThrow(LayerService::notFound);
        JsonNode features = features(a, file, fileName);
        repo.deleteFeatures(code);
        int n = load(a, file, fileName, code, features, layer.name(), layer.source(), layer.refDate(), nameField);
        repo.touchFile(code, fileName, a.userId());
        uploads.record(UploadLog.LAYER_GEOJSON, fileName, file.length, a.userId(), null, true, n, layer.name() + " 도형 바꿈");
        return repo.find(code).orElseThrow();
    }

    /** 파일로 올린 레이어만 지운다. 처음부터 넣은 기본 레이어는 공개를 끄는 것으로 숨긴다 */
    @Transactional
    public void delete(String code) {
        LayerRow layer = repo.find(code).orElseThrow(LayerService::notFound);
        if (!layer.uploaded()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "기본 레이어는 지우지 않고 공개를 꺼서 숨깁니다");
        }
        repo.deleteUploaded(code);
    }

    /** 파일 크기 · 형식 · 좌표계 확인 후 도형 목록 */
    private JsonNode features(Actor a, byte[] file, String fileName) {
        String lower = fileName == null ? "" : fileName.toLowerCase();
        if (file.length == 0 || file.length > MAX_BYTES) {
            throw fail(a, file, fileName, "20MB 이하 GeoJSON 파일만 올릴 수 있습니다");
        }
        if (!lower.endsWith(".geojson") && !lower.endsWith(".json")) {
            throw fail(a, file, fileName, "GeoJSON(.geojson · .json) 파일만 올릴 수 있습니다. SHP 는 GeoJSON 으로 바꿔 올려 주세요");
        }
        JsonNode root;
        try {
            root = json.readTree(file);
        } catch (RuntimeException e) {
            throw fail(a, file, fileName, "GeoJSON 으로 읽을 수 없는 파일입니다");
        }
        JsonNode crs = root.path("crs").path("properties").path("name");
        if (crs.isString() && !crs.asString().contains("CRS84") && !crs.asString().endsWith("4326")) {
            throw fail(a, file, fileName, "좌표계가 경위도(WGS84)가 아닙니다(" + crs.asString() + "). 경위도로 바꿔 올려 주세요");
        }
        JsonNode features = "Feature".equals(root.path("type").asString()) ? json.createArrayNode().add(root) : root.path("features");
        if (!features.isArray() || features.isEmpty()) {
            throw fail(a, file, fileName, "도형(features)이 없습니다. FeatureCollection 으로 올려 주세요");
        }
        return features;
    }

    /** 도형을 넣는다. 면(Polygon · MultiPolygon)만 넣고, 다 넣은 뒤 국내 좌표 범위인지 본다 */
    private int load(Actor a, byte[] file, String fileName, String code, JsonNode features, String layerName, String source, String refDate,
                     String nameField) {
        String src = source == null || source.isBlank() ? "관리자 등록 레이어(" + fileName + ")" : source;
        int n = 0;
        int no = 0;
        for (JsonNode f : features) {
            no++;
            JsonNode g = f.path("geometry");
            String type = g.path("type").asString();
            if (!"Polygon".equals(type) && !"MultiPolygon".equals(type)) {
                continue;
            }
            String name = featureName(f.path("properties"), nameField);
            try {
                if (repo.insertFeature(code, name == null ? layerName + " " + no : name, json.writeValueAsString(g), src, refDate)) {
                    n++;
                }
            } catch (RuntimeException e) {
                throw fail(a, file, fileName, no + "번째 도형을 읽지 못했습니다");
            }
        }
        if (n == 0) {
            throw fail(a, file, fileName, "면(Polygon · MultiPolygon) 도형이 없습니다");
        }
        if (!repo.insideKorea(code)) {
            throw fail(a, file, fileName, "도형이 국내 좌표 범위 밖입니다. 좌표계가 경위도(WGS84)인지 확인해 주세요");
        }
        return n;
    }

    /** 이름 칸: 정한 칸 → 흔한 이름 칸 → 첫 글자 속성 */
    static String featureName(JsonNode props, String nameField) {
        if (props == null || !props.isObject()) {
            return null;
        }
        if (nameField != null && !nameField.isBlank() && props.path(nameField).isString()) {
            return trim(props.path(nameField).asString());
        }
        for (String k : NAME_KEYS) {
            if (props.path(k).isString() && !props.path(k).asString().isBlank()) {
                return trim(props.path(k).asString());
            }
        }
        for (Map.Entry<String, JsonNode> e : props.properties()) {
            if (e.getValue().isString() && !e.getValue().asString().isBlank()) {
                return trim(e.getValue().asString());
            }
        }
        return null;
    }

    private static String trim(String s) {
        String t = s.trim();
        return t.length() > 200 ? t.substring(0, 200) : t;
    }

    /** 실패를 업로드 현황에 남기고 400 */
    private ApiException fail(Actor a, byte[] file, String fileName, String message) {
        uploads.record(UploadLog.LAYER_GEOJSON, fileName, file.length, a.userId(), null, false, null, message);
        return new ApiException(HttpStatus.BAD_REQUEST, message);
    }

    private static ApiException notFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "없는 레이어입니다");
    }
}
