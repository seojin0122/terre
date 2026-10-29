package kr.terre.domain.map.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

/** 같은 시점에 읽은 레이어 구성과 공개 도형 변경 번호. */
public record MapLayers(String revision, List<MapLayer> layers) {

    public MapLayers {
        layers = List.copyOf(layers);
    }

    public static MapLayers from(List<MapLayer> layers, String featureRevision) {
        MessageDigest digest = sha256();
        // 원본 자료가 같아도 표시용 합집합 방식이 바뀌면 타일 주소의 revision을 갱신한다.
        add(digest, "protected-display-groups-v1");
        add(digest, featureRevision);
        for (MapLayer layer : layers) {
            add(digest, layer.code());
            add(digest, layer.name());
            add(digest, layer.color());
            add(digest, Boolean.toString(layer.defaultOn()));
            add(digest, Boolean.toString(layer.sensitiveArea()));
            add(digest, layer.sensitiveType());
            add(digest, layer.source());
            add(digest, layer.refDate());
            add(digest, Boolean.toString(layer.dashed()));
        }
        return new MapLayers(HexFormat.of().formatHex(digest.digest()), layers);
    }

    private static void add(MessageDigest digest, String value) {
        byte[] bytes = value == null ? null : value.getBytes(StandardCharsets.UTF_8);
        // 길이도 함께 넣어 null·빈 값과 필드 경계가 서로 섞이지 않게 한다.
        digest.update(((bytes == null ? -1 : bytes.length) + ":").getBytes(StandardCharsets.UTF_8));
        if (bytes != null) {
            digest.update(bytes);
        }
    }

    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("레이어 변경 번호를 만들 수 없습니다.", e);
        }
    }
}
