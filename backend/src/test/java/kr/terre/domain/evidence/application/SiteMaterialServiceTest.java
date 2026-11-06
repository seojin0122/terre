package kr.terre.domain.evidence.application;

import kr.terre.global.storage.AttachmentStore;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import kr.terre.domain.evidence.model.*;
import kr.terre.global.security.actor.MemberRole;
import kr.terre.domain.site.application.SiteAccess;
import kr.terre.global.exception.CustomException;
import kr.terre.global.exception.ErrorCode;
import kr.terre.global.security.actor.Actor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.SimpleTransactionStatus;

class SiteMaterialServiceTest {
    private final AttachmentStore.LocalCopy summaryCopy=mock(AttachmentStore.LocalCopy.class);
    private final UploadService uploads=mock(UploadService.class);
    private final SiteMaterialRepository repository=mock(SiteMaterialRepository.class);
    private final SiteAccess sites=mock(SiteAccess.class);
    private final AttachmentStore files=mock(AttachmentStore.class);
    private final MaterialPdfReader pdf=mock(MaterialPdfReader.class);
    private final PlatformTransactionManager tx=mock(PlatformTransactionManager.class);
    private final MaterialTransactionFailure transactionFailure=mock(MaterialTransactionFailure.class);
    private final SiteMaterialService service=new SiteMaterialService(uploads,repository,sites,files,pdf,tx,transactionFailure);
    private final Actor owner=new Actor(1,MemberRole.CORP,2L);
    private final SiteMaterial.Metadata metadata=new SiteMaterial.Metadata(SiteMaterial.Type.POST_SURVEY,2025,"2차년도",null,"전체 지구");
    private final UploadService.Prepared staged=new UploadService.Prepared("원본.pdf","application/pdf",new AttachmentStore.Stored("file.pdf","hash",10));
    private final SiteMaterial material=new SiteMaterial(5,2,3,4,SiteMaterial.Type.POST_SURVEY,2025,"2차년도",null,"전체 지구",2,0,OffsetDateTime.now(),OffsetDateTime.now());

    /** 저장소가 열어 준 사본 대역. 닫아도 파일을 지우지 않는다. */
    private static AttachmentStore.LocalCopy copy(Path path) {
        return new AttachmentStore.LocalCopy() {
            @Override public Path path() { return path; }
            @Override public void close() { }
        };
    }

    @BeforeEach void prepare() throws Exception {
        when(tx.getTransaction(any())).thenAnswer(i->new SimpleTransactionStatus());
        when(sites.orgIdOf(owner,3)).thenReturn(2L);
        when(sites.belongsToOrg(3,2)).thenReturn(true);
        when(uploads.stage(eq(owner),anyString(),anyLong(),any())).thenReturn(staged);
        when(files.open("file.pdf")).thenReturn(Optional.of(copy(Path.of("file.pdf"))));
        when(pdf.pageCount(Path.of("file.pdf"))).thenReturn(2);
        when(uploads.persist(owner,staged)).thenReturn(new UploadService.Uploaded(4,"원본.pdf",10,OffsetDateTime.now()));
        when(repository.insert(2,3,4,metadata,2,1)).thenReturn(material);
        when(summaryCopy.path()).thenReturn(Path.of("file.pdf"));
        when(uploads.download(owner,4)).thenReturn(new UploadService.Download(summaryCopy,"원본.pdf","application/pdf"));
        when(repository.originalFingerprint(5)).thenReturn(Optional.of("hash"));
        when(files.fingerprint(Path.of("file.pdf"))).thenReturn("hash");
    }
    @Test void 파일전송과_쪽검사를_마친_후_짧은트랜잭션으로_등록한다() {
        assertThat(service.register(owner,3,metadata,"원본.pdf",10,()->null).material()).isEqualTo(material);
        var order=inOrder(uploads,pdf,tx,repository);
        order.verify(uploads).stage(eq(owner),eq("원본.pdf"),eq(10L),any());
        order.verify(pdf).pageCount(Path.of("file.pdf"));
        order.verify(tx).getTransaction(any());
        order.verify(uploads).persist(owner,staged);
        order.verify(repository).insert(2,3,4,metadata,2,1);
        order.verify(tx).commit(any());
        verify(uploads,never()).discard(any());
    }
    @Test void 기존_업로드처럼_확장자_뒤_공백과_대문자를_허용한다() {
        assertThat(service.register(owner,3,metadata,"원본.PDF ",10,()->null).material()).isEqualTo(material);
        verify(uploads).stage(eq(owner),eq("원본.PDF "),eq(10L),any());
    }
    @Test void 커밋시점에_실패해도_이번요청의_신규파일을_정리한다() {
        var rollback=new UnexpectedRollbackException("synthetic confirmed rollback");
        when(transactionFailure.rollbackConfirmed(rollback)).thenReturn(true);
        doThrow(rollback).when(tx).commit(any());
        assertThatThrownBy(()->service.register(owner,3,metadata,"원본.pdf",10,()->null)).isInstanceOf(UnexpectedRollbackException.class);
        verify(uploads).discard(staged);
    }
    @Test void 커밋응답이_유실되어도_등록된_파일은_지우지_않는다() {
        doThrow(new TransactionSystemException("synthetic commit response loss")).when(tx).commit(any());
        when(repository.findByUpload(4)).thenReturn(Optional.of(material));
        assertThatThrownBy(()->service.register(owner,3,metadata,"원본.pdf",10,()->null)).isInstanceOf(TransactionSystemException.class);
        verify(uploads,never()).discard(any());
        verify(repository,never()).findByUpload(4);
    }
    @Test void 커밋결과가_불명확하고_행이_아직_안보여도_원본을_지우지_않는다() {
        doThrow(new TransactionSystemException("synthetic pending commit",new java.sql.SQLException("connection lost","08007")))
                .when(tx).commit(any());
        when(repository.findByUpload(4)).thenReturn(Optional.empty());
        assertThatThrownBy(()->service.register(owner,3,metadata,"원본.pdf",10,()->null)).isInstanceOf(TransactionSystemException.class);
        verify(uploads,never()).discard(any());
    }
    @Test void 커밋결과를_DB에서_재확인하지_못해도_원본은_보존한다() {
        doThrow(new TransactionSystemException("synthetic commit response loss")).when(tx).commit(any());
        when(repository.findByUpload(4)).thenThrow(new IllegalStateException("synthetic unavailable database"));
        assertThatThrownBy(()->service.register(owner,3,metadata,"원본.pdf",10,()->null)).isInstanceOf(TransactionSystemException.class);
        verify(uploads,never()).discard(any());
    }
    @Test void 메타데이터저장실패는_롤백하고_신규파일을_정리한다() {
        when(repository.insert(2,3,4,metadata,2,1)).thenThrow(new IllegalStateException("synthetic"));
        assertThatThrownBy(()->service.register(owner,3,metadata,"원본.pdf",10,()->null)).isInstanceOf(IllegalStateException.class);
        verify(tx).rollback(any());
        verify(uploads).discard(staged);
    }
    @Test void 손상PDF는_DB등록없이_신규파일을_정리한다() {
        when(pdf.pageCount(any())).thenThrow(new CustomException(ErrorCode.INVALID_REQUEST));
        assertThatThrownBy(()->service.register(owner,3,metadata,"원본.pdf",10,()->null)).isInstanceOf(CustomException.class);
        verify(tx,never()).getTransaction(any());
        verify(uploads).discard(staged);
    }
    @Test void 새자료는_기업담당자만_등록하고_사후조사는_PDF만_받는다() {
        assertThatThrownBy(()->service.register(new Actor(9,MemberRole.ADMIN,null),3,metadata,"원본.pdf",10,()->null))
                .hasFieldOrPropertyWithValue("errorCode",ErrorCode.FORBIDDEN);
        assertThatThrownBy(()->service.register(owner,3,metadata,"원본.xlsx",10,()->null))
                .hasFieldOrPropertyWithValue("errorCode",ErrorCode.UPLOAD_TYPE_INVALID);
        verify(uploads,never()).stage(any(),anyString(),anyLong(),any());
    }
    @Test void 타기업과_컨설턴트는_새자료를_조회하지_못한다() {
        when(repository.find(5)).thenReturn(Optional.of(material));
        assertThatThrownBy(()->service.read(new Actor(9,MemberRole.CORP,8L),5)).hasFieldOrPropertyWithValue("errorCode",ErrorCode.UPLOAD_NOT_FOUND);
        assertThatThrownBy(()->service.read(new Actor(9,MemberRole.CONSULTANT,null),5)).hasFieldOrPropertyWithValue("errorCode",ErrorCode.UPLOAD_NOT_FOUND);
    }
    @Test void 실제쪽을_넘는_요약표는_변경하지_않는다() {
        when(repository.find(5)).thenReturn(Optional.of(material));
        var row=new SurveySummary("BOD","2025년",null,null,"0","mg/L",null,null,null,3);
        assertThatThrownBy(()->service.replaceSummary(owner,5,0,List.of(row))).hasFieldOrPropertyWithValue("errorCode",ErrorCode.INVALID_REQUEST);
        verify(repository,never()).replaceSummaries(anyLong(),anyLong(),anyList(),anyLong());
    }
    @Test void 지난수정번호로_기존값을_덮어쓰지_못한다() {
        when(repository.find(5)).thenReturn(Optional.of(material));
        when(repository.replaceSummaries(5,0,List.of(),1)).thenReturn(false);
        assertThatThrownBy(()->service.replaceSummary(owner,5,0,List.of())).hasFieldOrPropertyWithValue("errorCode",ErrorCode.MATERIAL_CONFLICT);
        verify(tx).rollback(any());
    }
    @Test void 원본이_바뀌면_요약표를_새로저장하지_않고_과거내용은_조회한다() throws Exception {
        when(repository.find(5)).thenReturn(Optional.of(material));
        when(files.fingerprint(Path.of("file.pdf"))).thenReturn("changed-hash");
        when(repository.summaries(5)).thenReturn(List.of());
        assertThatThrownBy(()->service.replaceSummary(owner,5,0,List.of())).hasFieldOrPropertyWithValue("errorCode",ErrorCode.UPLOAD_NOT_FOUND);
        verify(repository,never()).replaceSummaries(anyLong(),anyLong(),anyList(),anyLong());
        assertThat(service.read(owner,5).material()).isEqualTo(material);
    }

    @Test void 요약_수정_성공시_원본_사본을_반납한다() {
        when(repository.find(5)).thenReturn(Optional.of(material));
        when(repository.replaceSummaries(5,0,List.of(),1)).thenReturn(true);
        service.replaceSummary(owner,5,0,List.of());
        verify(summaryCopy).close();
    }
    @Test void 요약_지문이_다르거나_없어도_원본_사본을_반납한다() throws Exception {
        when(repository.find(5)).thenReturn(Optional.of(material));
        when(files.fingerprint(Path.of("file.pdf"))).thenReturn("changed-hash");
        assertThatThrownBy(()->service.replaceSummary(owner,5,0,List.of())).isInstanceOf(CustomException.class);
        verify(summaryCopy).close();
    }
    @Test void 요약_지문_읽기_실패에도_원본_사본을_반납한다() throws Exception {
        when(repository.find(5)).thenReturn(Optional.of(material));
        when(files.fingerprint(Path.of("file.pdf"))).thenThrow(new java.io.IOException("synthetic read failure"));
        assertThatThrownBy(()->service.replaceSummary(owner,5,0,List.of())).isInstanceOf(CustomException.class);
        verify(summaryCopy).close();
    }
    @Test void 요약_트랜잭션_실패에도_원본_사본을_반납한다() {
        when(repository.find(5)).thenReturn(Optional.of(material));
        doThrow(new TransactionSystemException("synthetic commit failure")).when(tx).commit(any());
        when(repository.replaceSummaries(5,0,List.of(),1)).thenReturn(true);
        assertThatThrownBy(()->service.replaceSummary(owner,5,0,List.of())).isInstanceOf(TransactionSystemException.class);
        verify(summaryCopy).close();
    }
}
