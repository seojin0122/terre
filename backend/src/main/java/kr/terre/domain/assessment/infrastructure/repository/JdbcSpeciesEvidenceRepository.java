package kr.terre.domain.assessment.infrastructure.repository;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import kr.terre.domain.assessment.model.SpeciesEvidence;
import kr.terre.domain.assessment.model.SpeciesEvidenceRepository;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;

@Repository
@RequiredArgsConstructor
public class JdbcSpeciesEvidenceRepository implements SpeciesEvidenceRepository {
    private final JdbcTemplate db;
    private final ObjectMapper json;

    @Override public String transactionId() {
        return safely(() -> db.queryForObject("SELECT pg_current_xact_id()::text",String.class));
    }

    @Override
    public Optional<String> regionAt(double lat,double lng) {
        return safely(() -> db.query("""
                SELECT code FROM admin_region WHERE level='EMD'
                  AND ST_Covers(geom,ST_SetSRID(ST_MakePoint(?,?),4326)) ORDER BY code LIMIT 1
                """,(rs,n) -> rs.getString(1),lng,lat).stream().findFirst());
    }

    @Override
    public List<SpeciesEvidence.Observation> observations(SpeciesEvidence.Input input) {
        return safely(() -> db.query("""
                WITH pt AS (SELECT ST_SetSRID(ST_MakePoint(?,?),4326)::geography AS g)
                SELECT s.ktsn,s.korean_name,s.scientific_name,s.taxon_group,s.endangered_grade,
                       min(ST_Distance(o.geom::geography,pt.g)) AS nearest
                FROM species_observation o JOIN species s ON s.ktsn=o.ktsn CROSS JOIN pt
                WHERE o.geom IS NOT NULL AND ST_DWithin(o.geom::geography,pt.g,?)
                GROUP BY s.ktsn ORDER BY s.endangered_grade NULLS LAST,nearest,s.ktsn
                """,(rs,n) -> new SpeciesEvidence.Observation(rs.getString("ktsn"),rs.getString("korean_name"),
                        rs.getString("scientific_name"),rs.getString("taxon_group"),rs.getString("endangered_grade"),
                        rs.getDouble("nearest")),input.lng(),input.lat(),input.maxRadiusM()));
    }

    @Override
    public boolean saveFresh(long assessmentId,SpeciesEvidence evidence) {
        return safely(() -> {
            var input = evidence.input();
            var metadata = new Metadata(1,evidence.regionCode(),input.coreRadiusM(),evidence.summary(),
                    evidence.species().stream().map(FrozenSpecies::from).toList());
            // xmin과 생성 시각을 함께 검사해 과거 진단 UPDATE·소급 적용을 차단한다.
            int changed = db.update("""
                    WITH notes AS (SELECT ?::jsonb AS value)
                    UPDATE assessment a SET summary=a.summary || jsonb_build_object(
                      'endangeredVerified',?::bigint,'speciesEvidence',?::jsonb,
                      'locationReasons',CASE WHEN coalesce(nullif(a.summary->'locationReasons','null'::jsonb),'[]'::jsonb) @> notes.value
                        THEN coalesce(nullif(a.summary->'locationReasons','null'::jsonb),'[]'::jsonb)
                        ELSE coalesce(nullif(a.summary->'locationReasons','null'::jsonb),'[]'::jsonb) || notes.value END)
                    FROM site s,notes WHERE a.id=? AND s.id=a.site_id AND a.site_input_revision=s.input_revision
                      AND a.xmin=pg_current_xact_id()::xid AND a.created_at=transaction_timestamp()
                      AND ST_X(s.geom)=? AND ST_Y(s.geom)=? AND a.radius_m=?::integer[]
                      AND jsonb_typeof(a.summary)='object'
                      AND (a.summary->'locationReasons' IS NULL OR a.summary->'locationReasons'='null'::jsonb
                        OR jsonb_typeof(a.summary->'locationReasons')='array')
                      AND a.result_snapshot IS NULL AND NOT jsonb_exists(a.summary,'speciesEvidence')
                      AND NOT EXISTS(SELECT 1 FROM spatial_finding f WHERE f.assessment_id=a.id AND f.kind='SPECIES')
                    """,json.writeValueAsString(evidence.approvalReasons()),evidence.summary().endangeredVerified(),
                    json.writeValueAsString(metadata),assessmentId,input.lng(),input.lat(),
                    "{"+input.radiiM().stream().map(String::valueOf).collect(Collectors.joining(","))+"}");
            if (changed == 0) return false;
            if (!evidence.species().isEmpty()) db.batchUpdate("""
                    INSERT INTO spatial_finding(assessment_id,kind,ref_id,label,distance_m,radius_m,source,confidence,verification)
                    VALUES(?,'SPECIES',?,?,?,?,?,?,?)
                    """,evidence.species(),1000,(ps,s) -> {
                ps.setLong(1,assessmentId); ps.setString(2,s.ktsn()); ps.setString(3,s.koreanName());
                ps.setBigDecimal(4,s.nearestM()); ps.setInt(5,s.withinRadiusM()); ps.setString(6,s.source());
                ps.setString(7,s.confidence()); ps.setString(8,s.verification().name());
            });
            long saved = db.queryForObject("SELECT count(*) FROM spatial_finding WHERE assessment_id=? AND kind='SPECIES'",Long.class,assessmentId);
            if (saved != evidence.species().size()) throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
            return true;
        });
    }

    @Override public Optional<Long> siteId(long assessmentId) {
        return safely(() -> db.query("SELECT site_id FROM assessment WHERE id=?",(rs,n)->rs.getLong(1),assessmentId)
                .stream().findFirst());
    }

    @Override
    public Optional<Stored> find(long assessmentId) {
        return safely(() -> {
            var rows = db.query("SELECT site_id,summary->'speciesEvidence' AS metadata FROM assessment WHERE id=?",
                    (rs,n) -> new Header(rs.getLong("site_id"),rs.getString("metadata")),assessmentId);
            if (rows.isEmpty()) return Optional.empty();
            var header = rows.get(0);
            // 기록되지 않은 과거 진단을 현재 후보나 종 목록으로 보충하지 않는다.
            if (header.metadata() == null) {
                var legacy = db.query("""
                        SELECT ref_id,label,distance_m,radius_m,source,confidence,verification FROM spatial_finding
                        WHERE assessment_id=? AND kind='SPECIES' ORDER BY id
                        """,(rs,n) -> new SpeciesEvidence.Finding(rs.getString("ref_id"),rs.getString("label"),null,null,null,
                        rs.getBigDecimal("distance_m"),rs.getObject("radius_m",Integer.class),rs.getString("source"),
                        rs.getString("confidence"),SpeciesEvidence.Verification.valueOf(rs.getString("verification"))),assessmentId);
                return Optional.of(new Stored(header.siteId(),false,null,legacy));
            }
            Metadata metadata;
            Map<String,FrozenSpecies> byKtsn;
            try {
                metadata = json.readValue(header.metadata(),Metadata.class);
                if (metadata == null || metadata.version()!=1 || metadata.coreRadiusM()<=0
                        || metadata.summary()==null || metadata.species()==null) throw new IllegalArgumentException();
                byKtsn = metadata.species().stream().collect(Collectors.toMap(FrozenSpecies::ktsn,Function.identity()));
                for (var s : metadata.species()) {
                    if (s.ktsn()==null || s.ktsn().isBlank()) throw new IllegalArgumentException();
                    SpeciesEvidence.Verification.valueOf(s.verification());
                }
            }
            catch (RuntimeException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
            var findings = db.query("""
                    SELECT ref_id,distance_m,radius_m,source,confidence,verification FROM spatial_finding
                    WHERE assessment_id=? AND kind='SPECIES' ORDER BY id
                    """,(rs,n) -> {
                var s = byKtsn.get(rs.getString("ref_id"));
                if (s == null || !s.verification().equals(rs.getString("verification")))
                    throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
                return new SpeciesEvidence.Finding(s.ktsn(),s.koreanName(),s.scientificName(),s.taxonGroup(),s.grade(),
                        rs.getBigDecimal("distance_m"),rs.getObject("radius_m",Integer.class),rs.getString("source"),rs.getString("confidence"),
                        SpeciesEvidence.Verification.valueOf(s.verification()));
            },assessmentId);
            if (findings.size()!=metadata.species().size()) throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE);
            return Optional.of(new Stored(header.siteId(),true,metadata.summary(),findings));
        });
    }

    private record Header(long siteId,String metadata) {}
    public record Metadata(int version,String regionCode,int coreRadiusM,SpeciesEvidence.Summary summary,List<FrozenSpecies> species) {}
    /** 공개될 수 있는 summary에는 관측 거리·좌표·기록 건수를 넣지 않는다. */
    public record FrozenSpecies(String ktsn,String koreanName,String scientificName,String taxonGroup,String grade,String verification) {
        static FrozenSpecies from(SpeciesEvidence.Finding s) {
            return new FrozenSpecies(s.ktsn(),s.koreanName(),s.scientificName(),s.taxonGroup(),s.grade(),s.verification().name());
        }
    }

    private static <T> T safely(Supplier<T> operation) {
        try { return operation.get(); }
        catch (DataAccessException e) { throw new CustomException(ErrorCode.SERVICE_UNAVAILABLE); }
    }
}
