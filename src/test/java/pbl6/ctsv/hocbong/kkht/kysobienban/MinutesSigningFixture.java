package pbl6.ctsv.hocbong.kkht.kysobienban;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.time.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.*;
import org.springframework.transaction.support.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.entity.KiemTraKetQua;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.ca.CaProviderDtos.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real service/access/worker/PDF checks; persistence, Auth, grants, CA and storage are explicit doubles. */
class MinutesSigningFixture {
    final KyBienBanRepository repo=mock(KyBienBanRepository.class);
    final FoundationAccess identities=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);
    final AuthAccess auth=mock(AuthAccess.class);
    final ManagedFiles files=mock(ManagedFiles.class);
    final CaDutClient ca=mock(CaDutClient.class);
    final NhatKyHocBongWriter audit=mock(NhatKyHocBongWriter.class);
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final MockEnvironment env=new MockEnvironment();
    final Instant now=Instant.parse("2026-12-22T00:00:00Z");
    final Map<Long,ManagedFiles.Pdf> pdfs=new HashMap<>();
    final Map<UUID,byte[]> providerFiles=new HashMap<>();
    final List<KyBienBanState.Step> steps=new ArrayList<>();
    final List<NhatKyHocBongWriter.SuKien> events=new ArrayList<>();
    final Map<Long,AuthAccess.Principal> principals=new HashMap<>();
    final UUID e=UUID.randomUUID(),c=UUID.randomUUID(),category=UUID.randomUUID();
    final KyBienBanAccess access;
    final KyBienBanService service;
    final KyBienBanRepository.Source source;
    KyBienBanState.Request request;
    boolean permitted=true;
    long sequence=1000;
    final PlatformTransactionManager manager=new AbstractPlatformTransactionManager(){
        protected Object doGetTransaction(){return new Object();}
        protected void doBegin(Object transaction,TransactionDefinition definition){}
        protected void doCommit(DefaultTransactionStatus status){}
        protected void doRollback(DefaultTransactionStatus status){}
    };
    MinutesSigningFixture()throws Exception {this(KyHoSoPlan.MINUTES);}
    final SigningIdentityPort signing=mock(SigningIdentityPort.class);
    MinutesSigningFixture(KyHoSoPlan plan)throws Exception {
        env.setProperty("ctsv.hocbong.signing.category-id",category.toString());
        var beans=new StaticListableBeanFactory(Map.of("files",files,"ca",ca));
        when(repo.plan()).thenReturn(plan);when(repo.contextVersion(any())).thenReturn(new byte[8]);
        access=new KyBienBanAccess(identities,roles,authz,auth,signing,plan);
        service=new KyBienBanService(repo,access,new KyBienBanOptions(env),beans.getBeanProvider(ManagedFiles.class),beans.getBeanProvider(CaDutClient.class),json,audit,manager);
        for(long user:List.of(11L,12L,13L,14L)){
            var p=new AuthAccess.Principal("issuer",UUID.randomUUID(),0);principals.put(user,p);when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(user,null,p));
            when(signing.lockForSigning(user,p.accountId())).thenReturn(Optional.of(new SigningIdentityPort.SigningIdentity(
                    new FoundationAuthzPort.UserIdentity(user,null,user),p.accountId(),"Synthetic","member"+user+"@example.test")));
            when(auth.verifyAccessToken("u"+user)).thenReturn(p);
        }
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->permitted&&((Long)i.getArgument(0))<14?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),anyString())).thenAnswer(i->{long user=i.getArgument(0);String role=i.getArgument(2);return user>=11&&user<=13&&KyBienBanPolicy.role((int)user-10).equals(role)?Optional.of(new FoundationRoleAccess.ActiveRole(user+100)):Optional.empty();});
        var review=mock(KiemTraKetQua.class);when(review.getId()).thenReturn(8L);when(review.getDotXetId()).thenReturn(1L);when(review.getNguoiGuiId()).thenReturn(11L);when(review.getNguoiKiemTraId()).thenReturn(12L);when(review.getPhienBan()).thenReturn(new byte[8]);
        source=new KyBienBanRepository.Source(review,2,"Đợt 1",900);
        when(repo.source(8)).thenReturn(source);when(repo.source(longThat(id->id!=8))).thenThrow(new pbl6.ctsv.hocbong.exception.HocBongFailure(404,"NOT_FOUND"));
        when(repo.now()).thenAnswer(i->OffsetDateTime.ofInstant(now,ZoneOffset.UTC));when(repo.request(8)).thenAnswer(i->Optional.ofNullable(request));when(repo.steps(anyLong())).thenAnswer(i->steps);
        when(repo.prepared(anyLong(),any())).thenAnswer(i->request!=null&&request.actor==(Long)i.getArgument(0)&&request.key.equals(i.getArgument(1))?Optional.of(request):Optional.empty());
        when(repo.command(anyLong(),any())).thenAnswer(i->steps.stream().filter(s->Objects.equals(s.actor,i.getArgument(0))&&Objects.equals(s.key,i.getArgument(1))).findFirst());
        when(repo.reviewOf(anyLong())).thenReturn(8L);
        doAnswer(i->{Object v=i.getArgument(0);if(v instanceof KyBienBanState.Request q){q.id=100L;q.version=new byte[8];request=q;}else{var s=(KyBienBanState.Step)v;s.id=100L+s.order;steps.add(s);}return null;}).when(repo).save(any());
        doAnswer(i->{request.version=java.nio.ByteBuffer.allocate(8).putLong(++sequence).array();return null;}).when(repo).touch(any());
        doAnswer(i->{var event=(NhatKyHocBongWriter.SuKien)i.getArgument(0);assertThat(event.vaiTroId()).isNotNull();events.add(event);return null;}).when(audit).ghi(any());
        byte[] original;try(var doc=new PDDocument();var out=new ByteArrayOutputStream()){doc.addPage(new PDPage());doc.save(out);original=out.toByteArray();}
        pdfs.put(900L,new ManagedFiles.Pdf(900,"original.pdf",CaPdfPreflight.sha256(original),original));
        when(files.describeScoped(anyLong())).thenAnswer(i->{var f=pdfs.get((Long)i.getArgument(0));return new ManagedFiles.Scoped(new ManagedFiles.Info(f.id(),11L,f.name(),f.bytes().length,f.sha256(),true),KyBienBanService.SCOPE,true);});
        when(files.read(anyLong())).thenAnswer(i->{outside();return pdfs.get((Long)i.getArgument(0));});
        when(files.committed(any(),anyLong(),anyString())).thenReturn(Optional.empty());
        when(files.store(anyString(),any(),anyLong(),any(),anyString())).thenAnswer(this::store);
        when(ca.certificates(anyString())).thenAnswer(i->{outside();String email=i.getArgument(0);UUID id=email.startsWith("member12@")?c:e;return new Certificates(email,List.of(new Certificate(id,id,"CA "+email,id.toString(),"active",now.minusSeconds(86400),now.plusSeconds(86400),true,true)));});
        when(ca.upload(any(),anyString(),any())).thenAnswer(i->{outside();CaPdfPreflight.Input input=i.getArgument(0);var id=UUID.randomUUID();providerFiles.put(id,input.bytes());return new Uploaded(id,input.sha256(),category,1,"draft",false);});
        when(ca.sign(any(),any(),anyString(),anyString(),any())).thenAnswer(i->{outside();UUID doc=i.getArgument(0),certificate=i.getArgument(1);byte[] input=providerFiles.get(doc),output=pbl6.ctsv.ca.CaPdfSignatureVerifierTest.signed(input,certificate.equals(e)?101:202);providerFiles.put(doc,output);return new Receipt(UUID.randomUUID(),doc,certificate,certificate.toString(),i.getArgument(2),i.getArgument(3),CaPdfPreflight.sha256(input),CaPdfPreflight.sha256(output),now,"valid");});
        when(ca.download(any())).thenAnswer(i->{outside();return providerFiles.get((UUID)i.getArgument(0));});
    }
    ManagedFiles.Info store(org.mockito.invocation.InvocationOnMock i) {
        outside();byte[] bytes=i.getArgument(3);long id=++sequence;var f=new ManagedFiles.Pdf(id,i.getArgument(4),CaPdfPreflight.sha256(bytes),bytes);pdfs.put(id,f);return new ManagedFiles.Info(id,i.getArgument(2),f.name(),bytes.length,f.sha256(),true);
    }
    static void outside(){assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("CA/storage HTTP must be outside SQL transaction").isFalse();}
    HocBongAccess.Caller caller(long user){return new HocBongAccess.Caller(principals.get(user),null);}
    KyBienBanDtos.Detail read(long user){return service.read(caller(user),()->8L);}
    void prepare(){var v=read(11);service.prepare(caller(11),()->new KyBienBanService.Prepare(8,UUID.randomUUID(),v.etag()));}
    KyBienBanDtos.Saved enqueue(int order){var v=read(10L+order);return service.sign(caller(10L+order),()->new KyBienBanService.Sign(8,order,new KyBienBanDtos.Command(new CaPdfPreflight.Box(1,50,50+order*80,150,50)),UUID.randomUUID(),v.etag()));}
}
