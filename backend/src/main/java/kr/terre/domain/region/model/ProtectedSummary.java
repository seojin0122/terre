package kr.terre.domain.region.model;

import java.util.List;

public record ProtectedSummary(boolean available, List<Overlap> areas, Total total) {
    public ProtectedSummary { areas = List.copyOf(areas); }
    public record Overlap(long id, String kind, String kindName, String name, double overlapKm2,
                          double shareOfRegion, String source, String asOf) {}
    public record Total(long designations, double overlapKm2, double shareOfRegion) {}
}
