package kr.terre.renewal.core;

import jakarta.validation.Valid;
import java.util.List;
import kr.terre.domain.inquiry.presentation.InquiryController;
import kr.terre.domain.inquiry.presentation.InquiryRequest;
import kr.terre.renewal.common.ApiException;
import kr.terre.renewal.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/renewal/inquiries")
@RequiredArgsConstructor
public class RenewalInquiryController {
    private final CurrentUser current;
    private final InquiryController nativeController;
    private final JdbcTemplate db;
    public record Row(long id,String ticketNo,String orgName,String siteName,String type,String activityGroup,
                      String contactName,String email,String wishPeriod,String message,String status,String createdAt) {}
    @PostMapping public Object create(@Valid @RequestBody InquiryRequest body) {
        return nativeController.create(current.actor().toNative(),body);
    }
    @GetMapping public List<Row> list() {
        if(!current.actor().isStaff())throw new ApiException(HttpStatus.FORBIDDEN,"문의 조회 권한이 없습니다");
        return db.query("""
            SELECT q.id,q.ticket_no,o.name AS org_name,s.name AS site_name,q.type,q.activity_group,q.contact_name,q.email,
                   q.wish_period,q.message,q.status,q.created_at::text AS created_at
            FROM inquiry q JOIN organization o ON o.id=q.org_id LEFT JOIN site s ON s.id=q.site_id
            ORDER BY q.id DESC LIMIT 500
            """,(rs,i)->new Row(rs.getLong("id"),rs.getString("ticket_no"),rs.getString("org_name"),rs.getString("site_name"),
                rs.getString("type"),rs.getString("activity_group"),rs.getString("contact_name"),rs.getString("email"),
                rs.getString("wish_period"),rs.getString("message"),rs.getString("status"),rs.getString("created_at")));
    }
}
