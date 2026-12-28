package pbl6.ctsv.foundation.authz;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthIdentityReadPort.AccountAuthState;
import pbl6.ctsv.hocbong.kkht.kysobienban.*;
import pbl6.ctsv.hocbong.web.*;
import pbl6.ctsv.shared.files.ManagedFiles;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual legacy + Foundation entry filters + HB controller. L2 service is a supplier-executing double. */
class HocBongPublicationEntryTest {
    MockMvc mvc;KyDanhSachService service;
    @BeforeEach void setup(){
        var json=new ObjectMapper();var account=UUID.randomUUID();var principal=new AuthAccess.Principal("SYN",account,0);var auth=mock(AuthAccess.class);when(auth.verifyAccessToken("token")).thenReturn(principal);
        var cache=new PermissionCatalogCache(at->new PermissionCatalogCache.VersionedRead(1,1,new PermissionResolver.PermissionCatalog(1,at,Map.of(),Map.of(),Map.of(),Map.of())),Clock.systemUTC());
        var entry=new AuthzEntryFilter(auth,p->new AuthzEntryFilter.LoadedEntry(new AccountAuthState(account,"SYN student",true,0L,true,List.of("ctsv.access")),new AuthzGrantReader.L1IdentityRecord(101,true,false,1,7L,null)),cache,json);
        service=mock(KyDanhSachService.class);
        when(service.publishedFilteredList(any(),any())).thenAnswer(i->{
            pbl6.ctsv.hocbong.access.HocBongAccess.Caller caller=i.getArgument(0);
            assertThat(caller.trustedIdentity().studentId()).isEqualTo(7);
            assertThat(caller.trustedIdentity().staffId()).isNull();
            java.util.function.Supplier<KyDanhSachService.PublishedQuery> parse=i.getArgument(1);
            var query=parse.get();
            assertThat(query).isEqualTo(new KyDanhSachService.PublishedQuery(0,20,null,null));
            return new KyDanhSachService.PublishedPage(List.of(),query.page(),query.size(),0);
        });
        when(service.publishedPdf(any(),any())).thenAnswer(i->{java.util.function.Supplier<Long> parse=i.getArgument(1);assertThat(parse.get()).isEqualTo(9);return new ManagedFiles.Pdf(10,"signed.pdf","a".repeat(64),"%PDF-SYN".getBytes());});
        mvc=MockMvcBuilders.standaloneSetup(new KetQuaCongBoController(service,auth)).setControllerAdvice(new HocBongErrors()).addFilters(new HocBongLegacyRouteFilter(),entry).build();
    }
    @Test void pureStudentCanReadCanonicalPublicationListAndPdfWithRealEntryContext()throws Exception{
        mvc.perform(get("/api/ctsv/hoc-bong/ca-nhan/kkht/ket-qua-cong-bo?page=0&size=20").header("Authorization","Bearer token").accept(KyDanhSachService.MEDIA)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        mvc.perform(get("/api/ctsv/hoc-bong/ca-nhan/kkht/ket-qua-cong-bo/9/noi-dung").header("Authorization","Bearer token").accept("application/pdf")).andExpect(status().isOk()).andExpect(content().contentType("application/pdf"));
    }
    @Test void studentStillCannotUseManagementAliasOrBypassBearerEntry()throws Exception{
        mvc.perform(get("/api/ctsv/hoc-bong/kkht/ket-qua-cong-bo").header("Authorization","Bearer token").accept(KyDanhSachService.MEDIA)).andExpect(status().isForbidden());
        mvc.perform(get("/api/ctsv/hoc-bong/ca-nhan/kkht/ket-qua-cong-bo").accept(KyDanhSachService.MEDIA)).andExpect(status().isUnauthorized());
        verifyNoInteractions(service);
    }
}
