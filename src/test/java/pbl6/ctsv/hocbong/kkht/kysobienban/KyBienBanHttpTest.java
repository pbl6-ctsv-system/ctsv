package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real HTTP parser/service/access; explicit persistence/Auth/CA/storage doubles. */
class KyBienBanHttpTest {
    MinutesSigningFixture f;
    MockMvc mvc;
    final String base="/api/ctsv/hoc-bong/quan-ly/kkht/ky-bien-ban",media=KyBienBanDtos.MEDIA;
    final String body="{\"geometry\":{\"page\":1,\"x\":50,\"y\":100,\"width\":150,\"height\":50},\"confirmReviewed\":true}";
    @BeforeEach void setup()throws Exception {
        f=new MinutesSigningFixture();mvc=MockMvcBuilders.standaloneSetup(new KyBienBanController(f.service,f.auth,f.json))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).addFilters((jakarta.servlet.Filter)(request,response,chain)->{
                var r=(jakarta.servlet.http.HttpServletRequest)request;String h=r.getHeader("Authorization");
                if(h!=null&&h.startsWith("Bearer u"))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(Long.parseLong(h.substring(8)),null,901L));
                chain.doFilter(request,response);
            }).build();
    }
    @Test void rolePermissionPrecedesBadIdsBodyAndProviderAccess()throws Exception {
        mvc.perform(post(base+"/BAD/buoc/BAD").header("Authorization","Bearer u14").contentType("application/json").content("{bad"))
            .andExpect(status().isForbidden());verifyNoInteractions(f.files,f.ca);
    }
    @Test void phtHasNoGlobalReadOfNotYetPresentedDossier()throws Exception {
        mvc.perform(get(base+"/8").header("Authorization","Bearer u13").accept(media)).andExpect(status().isNotFound());
        mvc.perform(get(base+"/8").header("Authorization","Bearer u12").accept(media)).andExpect(status().isOk()).andExpect(jsonPath("$.canPrepare").value(false));
    }
    @Test void acceptsExactlyOneCommandAndReturnsSameReceiptAfterLostAck()throws Exception {
        f.prepare();String tag=f.read(11).etag(),key=UUID.randomUUID().toString();
        for(int attempt=0;attempt<2;attempt++)mvc.perform(post(base+"/8/buoc/1").header("Authorization","Bearer u11").header("If-Match",tag).header("Idempotency-Key",key).accept(media).contentType("application/json").content(body))
            .andExpect(status().is(attempt==0?202:200)).andExpect(header().string("Idempotency-Replayed",attempt==0?"false":"true")).andExpect(jsonPath("$.state").value("queued"));
        mvc.perform(get(base+"/lenh/"+key).header("Authorization","Bearer u11").accept(media)).andExpect(status().isOk()).andExpect(jsonPath("$.order").value(1)).andExpect(jsonPath("$.reviewId").value("8"));
        mvc.perform(get(base+"/lenh/"+key).header("Authorization","Bearer u12").accept(media)).andExpect(status().isNotFound());
        verifyNoInteractions(f.ca);assertThat(f.steps.getFirst().operation).isNotNull();
    }
    @Test void keyReuseDifferentGeometryIs409AndOldTagNewKeyIs412()throws Exception {
        f.prepare();String tag=f.read(11).etag(),key=UUID.randomUUID().toString();
        mvc.perform(post(base+"/8/buoc/1").header("Authorization","Bearer u11").header("If-Match",tag).header("Idempotency-Key",key).accept(media).contentType("application/json").content(body)).andExpect(status().isAccepted());
        mvc.perform(post(base+"/8/buoc/1").header("Authorization","Bearer u11").header("If-Match",tag).header("Idempotency-Key",key).accept(media).contentType("application/json").content(body.replace("150","151"))).andExpect(status().isConflict());
        mvc.perform(post(base+"/8/buoc/1").header("Authorization","Bearer u11").header("If-Match",tag).header("Idempotency-Key",UUID.randomUUID().toString()).accept(media).contentType("application/json").content(body)).andExpect(status().isPreconditionFailed());
    }
    @Test void missingPreconditionAndWrongOrderAreRejectedWithoutCa()throws Exception {
        f.prepare();mvc.perform(post(base+"/8/buoc/1").header("Authorization","Bearer u11").header("Idempotency-Key",UUID.randomUUID().toString()).accept(media).contentType("application/json").content(body)).andExpect(status().is(428));
        mvc.perform(post(base+"/8/buoc/2").header("Authorization","Bearer u12").header("If-Match",f.read(12).etag()).header("Idempotency-Key",UUID.randomUUID().toString()).accept(media).contentType("application/json").content(body)).andExpect(status().isConflict());verifyNoInteractions(f.ca);
    }
    @Test void crossEndpointKeyIsRecheckedAfterPdfIoAndFencedBeforeRoot() {
        f.prepare();var detail=f.read(11);UUID key=UUID.randomUUID();
        var other=new KyBienBanState.Request();other.review=9;other.actor=11;other.key=key;
        doAnswer(i->{MinutesSigningFixture.outside();when(f.repo.prepared(11,key)).thenReturn(Optional.of(other));return f.pdfs.get(900L);}).when(f.files).read(900);
        assertThatThrownBy(()->f.service.sign(f.caller(11),()->new KyBienBanService.Sign(8,1,new KyBienBanDtos.Command(new pbl6.ctsv.shared.ca.CaPdfPreflight.Box(1,50,50,100,40)),key,detail.etag()))).hasMessage("KEY_REUSED");
        var order=inOrder(f.repo);order.verify(f.repo).commandFence(11,key);order.verify(f.repo).lock(8);order.verify(f.repo).commandFence(11,key);order.verify(f.repo).lock(8);
        assertThat(f.steps.getFirst().phase).isEqualTo("waiting");verifyNoInteractions(f.ca);
    }
    @Test void pdfRejectsForeignFileAndRechecksAuthorizationAfterStorage()throws Exception {
        mvc.perform(get(base+"/8/tep/901/noi-dung").header("Authorization","Bearer u11").accept("application/pdf")).andExpect(status().isNotFound());
        when(f.files.read(900)).thenAnswer(i->{f.permitted=false;return f.pdfs.get(900L);});
        mvc.perform(get(base+"/8/tep/900/noi-dung").header("Authorization","Bearer u11").accept("application/pdf")).andExpect(status().isForbidden());
    }
    @ParameterizedTest @ValueSource(strings={"/8?state=queued","/8?page=0","?page=0&size=101"})
    void rejectsUnknownOrInvalidQuery(String suffix)throws Exception {
        mvc.perform(get(base+suffix).header("Authorization","Bearer u11").accept(media)).andExpect(status().isBadRequest());
    }
    @Test void additiveListFiltersUseAuthorizedServiceAndRejectFakeStates()throws Exception {
        when(f.repo.readFiltered(any(),any())).thenReturn(new KyBienBanRepository.FilteredSources(List.of(),0));
        mvc.perform(get(base+"?academicYear=2026-2027&state=completed&page=1&size=20").header("Authorization","Bearer u11").accept(media))
            .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        verify(f.repo).readFiltered(any(),eq(new SigningListQuery(1,20,"2026-2027","completed")));
        for(String query:List.of("state=published","academicYear=2026-2028","state=waiting&state=waiting","q=unexpected"))
            mvc.perform(get(base+"?"+query).header("Authorization","Bearer u11").accept(media)).andExpect(status().isBadRequest());
        verifyNoInteractions(f.files,f.ca);
    }
    @Test void deniedListStillAuthorizesBeforeParsingFilters()throws Exception {
        clearInvocations(f.repo);
        mvc.perform(get(base+"?state=BAD").header("Authorization","Bearer u14").accept(media)).andExpect(status().isForbidden());
        verifyNoInteractions(f.repo);
    }

}
