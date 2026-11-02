package kr.terre.domain.species.model;

import java.net.URI;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** 카드의 고정 허용 목록 밖의 설정이나 라이선스가 불명확한 사진은 공개하지 않는다. */
public record SpeciesCardPolicy(Set<String> fields, boolean freeAccess, Status status) {
    public enum Status { DEFAULT, CONFIGURED, INVALID }
    private static final Set<String> ALLOWED = Set.of("ktsn","koreanName","scientificName","taxonGroup",
            "grade","photoUrl","photoCredit","photoPage");
    private static final Pattern LICENSE = Pattern.compile("(?:^| · )(?:CC0(?: 1\\.0)?|CC BY(?:-SA)?(?: (?:[1-4]\\.0|2\\.5))?|Public domain(?: mark)?|PDM(?: 1\\.0)?|PD|KOGL Type 1)(?: · |$)",Pattern.CASE_INSENSITIVE);

    public SpeciesCardPolicy { fields = Set.copyOf(fields); }
    public static SpeciesCardPolicy read(String fields, String free) {
        Set<String> selected = fields == null ? ALLOWED : fields.isBlank() ? Set.of()
                : Set.copyOf(Arrays.stream(fields.split(",",-1)).map(String::trim).toList());
        boolean valid = ALLOWED.containsAll(selected) && (free == null || free.equals("true") || free.equals("false"));
        return new SpeciesCardPolicy(valid ? selected : Set.of(), free == null || free.equals("true"),
                !valid ? Status.INVALID : fields == null && free == null ? Status.DEFAULT : Status.CONFIGURED);
    }
    public RegionSpecies.VisibleCard display(RegionSpecies.Card card) {
        Map<String,Object> values = new LinkedHashMap<>();
        values.put("ktsn",card.ktsn()); values.put("koreanName",card.koreanName());
        values.put("scientificName",card.scientificName()); values.put("taxonGroup",card.taxonGroup()); values.put("grade",card.grade());
        // 사진만 허용하고 저작자·원본 페이지를 숨기는 설정도 불완전한 출처이므로 사진 전체를 숨긴다.
        boolean photo = fields.containsAll(Set.of("photoUrl","photoCredit","photoPage")) && usablePhoto(card);
        values.put("photoUrl",photo ? card.photoUrl() : null);
        values.put("photoCredit",photo ? card.photoCredit() : null); values.put("photoPage",photo ? card.photoPage() : null);
        values.keySet().retainAll(fields);
        return new RegionSpecies.VisibleCard(Collections.unmodifiableMap(values));
    }
    public boolean photosVisible() { return fields.containsAll(Set.of("photoUrl","photoCredit","photoPage")); }
    public static boolean usablePhoto(RegionSpecies.Card card) {
        if (!https(card.photoUrl()) || !https(card.photoPage()) || card.photoCredit() == null) return false;
        var license = LICENSE.matcher(card.photoCredit());
        if (!license.find()) return false;
        // 로더의 '촬영자 · 라이선스 · 제공처'에서 촬영자 없이 라이선스만 있는 출처를 거른다.
        String artist = card.photoCredit().substring(0, license.start());
        return artist.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c));
    }
    private static boolean https(String value) {
        if (value==null || value.isBlank()) return false;
        try { URI u=URI.create(value); return "https".equalsIgnoreCase(u.getScheme()) && u.getHost()!=null && u.getUserInfo()==null; }
        catch (IllegalArgumentException e) { return false; }
    }
}
