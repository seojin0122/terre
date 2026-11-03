package kr.terre.domain.reference.infrastructure.repository;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import kr.terre.domain.reference.model.ActiveTableVersion;
import kr.terre.domain.reference.model.TableVersionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
class TableVersionRepositoryAdapter implements TableVersionRepository {

	private final JdbcTemplate jdbc;

	@Override
	public List<ActiveTableVersion> findAllActive() {
		return jdbc.query("""
				SELECT id, kind, label, uploaded_at, data_version, ref_date
				FROM table_version
				WHERE active
				ORDER BY kind
				""", (rs, rowNum) -> new ActiveTableVersion(rs.getLong("id"), rs.getString("kind"),
						rs.getString("label"), rs.getObject("uploaded_at", OffsetDateTime.class).toInstant(),
						rs.getString("data_version"), rs.getObject("ref_date", LocalDate.class)));
	}
}
