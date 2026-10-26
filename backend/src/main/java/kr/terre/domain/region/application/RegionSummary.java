package kr.terre.domain.region.application;

import java.util.List;
import kr.terre.domain.region.model.*;
import kr.terre.domain.species.application.RegionSpeciesView;

public record RegionSummary(List<Region> regions, RegionGeometry geometry, ElevationSummary elevation,
                            ElevationSummary.Status elevationStatus, ProtectedSummary protectedAreas, RegionSpeciesView species) {}
