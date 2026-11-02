package kr.terre.domain.species.infrastructure.repository;

import java.util.List;
import kr.terre.domain.species.model.SpeciesDisplayRepository;
import kr.terre.domain.species.model.SpeciesDisplaySelection;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
@RequiredArgsConstructor
public class JdbcSpeciesDisplayRepository implements SpeciesDisplayRepository {
    private final JdbcTemplate db;
    @Override public List<SpeciesDisplaySelection.Field> availableFields() {
        return db.query("""
                SELECT field_key,label FROM species_source_column
                WHERE active AND display_allowed AND field_key ~ '^source\\.[a-f0-9]{20}$'
                ORDER BY column_index,field_key
                """, (rs,n) -> new SpeciesDisplaySelection.Field(rs.getString(1),rs.getString(2)));
    }
}
