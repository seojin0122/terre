package kr.terre.renewal.material;
import kr.terre.renewal.security.Actor;
import org.springframework.stereotype.Component;
/** Delegate ownership/deleted-site checks to the team's authoritative site service. */
@Component
public class RenewalSiteAccess {
 private final kr.terre.domain.site.application.SiteAccess sites;
 private final org.springframework.jdbc.core.JdbcTemplate db;
 public RenewalSiteAccess(kr.terre.domain.site.application.SiteAccess sites,org.springframework.jdbc.core.JdbcTemplate db){this.sites=sites;this.db=db;}
 public record SiteRow(long id,long orgId,String name){}
 public SiteRow get(long id, Actor actor){var h=sites.headerOf(actor.toNative(),id);return new SiteRow(h.id(),h.orgId(),h.name());}
 public SiteRow lockForMaterial(long id,Actor actor){
  var h=get(id,actor);
  var alive=db.queryForList("SELECT id FROM site WHERE id=? AND org_id=? AND deleted_at IS NULL FOR SHARE",Long.class,id,h.orgId());
  if(alive.isEmpty())throw new kr.terre.renewal.common.ApiException(org.springframework.http.HttpStatus.NOT_FOUND,"사업장을 찾을 수 없습니다");
  return h;
 }
}
