package kr.terre.domain.species.model;

import java.util.List;

public interface RegionSpeciesRepository {
    RegionSpecies.Observations find(List<String> codes, RegionSpecies.Scope scope);
    boolean isFreeOrganization(long orgId);
}
