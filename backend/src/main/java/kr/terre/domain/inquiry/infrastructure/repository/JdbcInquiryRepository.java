package kr.terre.domain.inquiry.infrastructure.repository;

import java.time.LocalDate;
import java.util.Optional;
import kr.terre.domain.inquiry.model.InquiryDraft;
import kr.terre.domain.inquiry.model.InquiryReceipt;
import kr.terre.domain.inquiry.model.InquiryRepository;
import kr.terre.domain.inquiry.model.InquiryStatus;
import kr.terre.domain.inquiry.model.TicketNumber;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** 행 잠금과 일별 접수번호 할당을 한 DB 트랜잭션에서 처리한다. 기존 inquiry 계약은 바꾸지 않는다. */
@Repository
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
class JdbcInquiryRepository implements InquiryRepository {
    private final JdbcTemplate db;
    // 다른 업무의 advisory lock과 구별하는 접수번호 전용 이름 공간(INQR).
    private static final int TICKET_LOCK = 0x494E5152;

    @Override
    public Optional<Submitter> submitter(long memberId) {
        return db.query("""
                SELECT m.role, m.status, m.org_id, o.id IS NOT NULL AS organization_present
                FROM member m LEFT JOIN organization o ON o.id=m.org_id
                WHERE m.id=? FOR SHARE OF m
                """, (rs, i) -> new Submitter(rs.getString("role"), rs.getString("status"),
                rs.getObject("org_id", Long.class), rs.getBoolean("organization_present")), memberId).stream().findFirst();
    }

    @Override
    public boolean lockSite(long siteId, long orgId) {
        return !db.query("SELECT id FROM site WHERE id=? AND org_id=? FOR SHARE", (rs, i) -> rs.getLong(1),
                siteId, orgId).isEmpty();
    }

    @Override
    public InquiryReceipt create(long orgId, long memberId, InquiryDraft draft, LocalDate day) {
        // READ COMMITTED에서 기다린 뒤 다음 SELECT가 직전 접수의 커밋을 보게 한다.
        db.queryForList("SELECT pg_advisory_xact_lock(?, ?)", TICKET_LOCK, Math.toIntExact(day.toEpochDay()));
        String prefix = TicketNumber.prefix(day);
        Long sequence = db.queryForObject("""
                SELECT COALESCE(MAX(substring(ticket_no FROM '[0-9]+$')::bigint), 0)+1
                FROM inquiry WHERE ticket_no LIKE ? AND ticket_no ~ ?
                """, Long.class, prefix + "%", "^" + prefix + "[0-9]+$");
        String ticket = TicketNumber.of(day, sequence);
        Long id = db.queryForObject("""
                INSERT INTO inquiry(org_id, site_id, type, activity_group, contact_name, email,
                                    wish_period, message, status, ticket_no, created_by)
                VALUES(?,?,?,?,?,?,?,?,?,?,?) RETURNING id
                """, Long.class, orgId, draft.siteId(), draft.type().name(), draft.activityGroup(), draft.contactName(),
                draft.email(), draft.wishPeriod(), draft.message(), InquiryStatus.NEW.name(), ticket, memberId);
        return new InquiryReceipt(id, ticket, InquiryStatus.NEW);
    }
}
