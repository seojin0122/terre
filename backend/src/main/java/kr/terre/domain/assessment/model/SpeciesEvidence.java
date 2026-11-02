package kr.terre.domain.assessment.model;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

/** 실제 관측으로 찾은 종에 같은 읍면동의 승인 여부만 덧붙인다. 발견·위치 판정 값은 바꾸지 않는다. */
public record SpeciesEvidence(Input input, String regionCode, List<Finding> species) {
    public enum Verification { PREDICTED, VERIFIED }
    public record Input(double lat, double lng, List<Integer> radiiM, int coreRadiusM) {
        public Input {
            if (!Double.isFinite(lat) || !Double.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180
                    || radiiM == null || radiiM.isEmpty()
                    || radiiM.stream().anyMatch(r -> r == null || r <= 0))
                throw new IllegalArgumentException("진단 대표점과 양수 분석 반경을 확인해 주세요.");
            radiiM = radiiM.stream().distinct().sorted().toList();
            if (!radiiM.contains(coreRadiusM)) throw new IllegalArgumentException("기준 반경은 분석 반경에 포함되어야 합니다.");
        }
        public int maxRadiusM() { return radiiM.get(radiiM.size()-1); }
    }
    public record Observation(String ktsn, String koreanName, String scientificName, String taxonGroup,
                              String grade, double nearestM) {}
    public record Finding(String ktsn, String koreanName, String scientificName, String taxonGroup, String grade,
                          BigDecimal nearestM, Integer withinRadiusM, String source, String confidence, Verification verification) {}
    public record Summary(long speciesWithinCore, long endangeredWithinCore, long endangeredVerified) {
        public Summary {
            if (endangeredVerified < 0 || endangeredWithinCore < endangeredVerified || speciesWithinCore < endangeredWithinCore)
                throw new IllegalArgumentException("승인 보호종 수는 관측된 보호종 수를 넘을 수 없습니다.");
        }
    }

    public SpeciesEvidence {
        species = List.copyOf(species);
        if (species.stream().map(Finding::ktsn).distinct().count() != species.size())
            throw new IllegalArgumentException("같은 종은 한 번만 진단해야 합니다.");
    }

    public static SpeciesEvidence evaluate(Input input, String regionCode, List<Observation> observations, Set<String> approved) {
        List<Finding> findings = observations.stream().map(o -> {
            if (o.ktsn() == null || o.ktsn().isBlank() || !Double.isFinite(o.nearestM())
                    || o.nearestM() < 0 || o.nearestM() > input.maxRadiusM())
                throw new IllegalArgumentException("분석 범위 안의 매칭된 관측만 사용할 수 있습니다.");
            // 반경 선택은 원래 거리로 하고 반올림은 저장·표시에만 한다.
            int radius = input.radiiM().stream().filter(r -> o.nearestM() <= r).findFirst().orElseThrow();
            boolean verified = regionCode != null && approved.contains(o.ktsn());
            return new Finding(o.ktsn(), o.koreanName(), o.scientificName(), o.taxonGroup(), o.grade(),
                    BigDecimal.valueOf(Math.round(o.nearestM())), radius,
                    "종 관측 기록(컨설턴트 업로드)" + (verified ? " · 근거 검토 승인" : ""),
                    "MEDIUM", verified ? Verification.VERIFIED : Verification.PREDICTED);
        }).toList();
        return new SpeciesEvidence(input, regionCode, findings);
    }

    public Summary summary() {
        var core = species.stream().filter(s -> s.withinRadiusM() <= input.coreRadiusM()).toList();
        var endangered = core.stream().filter(s -> s.grade() != null).toList();
        return new Summary(core.size(), endangered.size(), endangered.stream()
                .filter(s -> s.verification() == Verification.VERIFIED).count());
    }

    public List<String> approvalReasons() {
        long count = summary().endangeredVerified();
        return count == 0 ? List.of() : List.of("그중 %d종은 컨설턴트가 검토 · 승인한 근거가 있습니다(Verified)".formatted(count));
    }
}
