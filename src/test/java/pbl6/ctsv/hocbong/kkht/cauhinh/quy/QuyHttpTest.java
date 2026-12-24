package pbl6.ctsv.hocbong.kkht.cauhinh.quy;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.controller.QuyController;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.QuyDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** MVC and authorization/strict parsing real; application, identities and transaction manager mocked. */
class QuyHttpTest {
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);final QuyService service=mock(QuyService.class);
    final String base="/api/ctsv/hoc-bong/kkht/dot-xet/7/quy",group=base+"/8/9",media=DotXetNhomDtos.MEDIA_TYPE;
    MockMvc mvc;
    @BeforeEach void setup(){
        for(String token:List.of("cv","sv","admin")){var p=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(p);when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,p));}
        when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
        mvc=MockMvcBuilders.standaloneSetup(new QuyController(auth,new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles)),service,new ObjectMapper().findAndRegisterModules()))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    @Test void authorizationPrecedesIdsBodyMediaAndQuery()throws Exception{
        mvc.perform(get(base.replace("/7/","/bad/")+"?fake=1")).andExpect(status().isUnauthorized());
        for(String token:List.of("sv","admin"))mvc.perform(put(group).header("Authorization","Bearer "+token).content("not-json")).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }
    @Test void listIsMetadataOnlyAndNoStore()throws Exception{
        when(service.danhSach(7)).thenReturn(new DanhSach("\"round\"","21",List.of()));
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk()).andExpect(content().contentType(media))
            .andExpect(header().string("Cache-Control","no-store")).andExpect(header().string("Vary","Accept")).andExpect(jsonPath("$.semesterId").value("21"));
        verify(service).danhSach(7);verifyNoMoreInteractions(service);
    }
    @Test void strictBodiesNeverAcceptClientMoneyOrDuplicateFields()throws Exception{
        for(String body:List.of("{}","{\"roundEtag\":1}","{\"roundEtag\":\"x\",\"openingBalance\":\"0\"}","{\"roundEtag\":\"x\",\"roundEtag\":\"y\"}","{\"roundEtag\":\"x\"} {}"))
            mvc.perform(post(group+"/xem-truoc").header("Authorization","Bearer cv").accept(media).contentType("application/json").content(body)).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
    @Test void strictReadsPagingAndMedia()throws Exception{
        for(String suffix:List.of("?foo=1","?page=0&page=1","?size=101"))mvc.perform(get(group+"/phien"+suffix).header("Authorization","Bearer cv").accept(media)).andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization","Bearer cv").accept("application/json")).andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media).content("{}")).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void unsupportedAndOversizedPayloadsFailBeforeUseCase()throws Exception{
        mvc.perform(post(group+"/xem-truoc").header("Authorization","Bearer cv").accept(media).contentType("text/plain").content("{}")).andExpect(status().isUnsupportedMediaType());
        mvc.perform(post(group+"/xem-truoc").header("Authorization","Bearer cv").accept(media).contentType("application/json").content(" ".repeat(1048577))).andExpect(status().isPayloadTooLarge());verifyNoInteractions(service);
    }
    @Test void previewAndPutPassDistinctRoundAndFundTokens()throws Exception{
        mvc.perform(post(group+"/xem-truoc").header("Authorization","Bearer cv").accept(media).contentType("application/json").content("{\"roundEtag\":\"\\\"round\\\"\"}")).andExpect(status().isOk());
        verify(service).xemTruoc(7,8,9,"\"round\"");
        when(service.luu(eq(7L),eq(8L),eq(9L),eq("\"round\""),eq("\"fund\""),eq("a".repeat(43)),any())).thenReturn(new DaLuu(new Quy("1","21","8","9","-1",null,true),"\"fund\"",false));
        mvc.perform(put(group).header("Authorization","Bearer cv").header("If-Match","\"fund\"").accept(media).contentType("application/json")
            .content("{\"roundEtag\":\"\\\"round\\\"\",\"previewRevision\":\""+"a".repeat(43)+"\"}"))
            .andExpect(status().isOk()).andExpect(header().string("ETag","\"fund\"")).andExpect(jsonPath("$.changed").value(false)).andExpect(jsonPath("$.fund.sourceOpeningBalance").value("-1"));
    }
    @Test void domainFailuresKeepTheirStatusAndNoStore()throws Exception{
        for(var f:List.of(new HocBongFailure(409,"FUND_BALANCE_MISSING"),new HocBongFailure(412,"VERSION_CONFLICT"),new HocBongFailure(428,"PRECONDITION_REQUIRED"))){
            doThrow(f).when(service).xemTruoc(7,8,9,"r");
            mvc.perform(post(group+"/xem-truoc").header("Authorization","Bearer cv").accept(media).contentType("application/json").content("{\"roundEtag\":\"r\"}"))
                .andExpect(status().is(f.status())).andExpect(jsonPath("$.code").value(f.code())).andExpect(header().string("Cache-Control","no-store"));
        }
    }
    @Test void unchangedPreviewExplicitlyReportsThatConfirmationIsNotRequired()throws Exception{
        when(service.xemTruoc(7,8,9,"r")).thenReturn(new XemTruoc(null,"\"fund\"","r","a".repeat(43),2,"300","100","24","124","72",List.of(),false));
        mvc.perform(post(group+"/xem-truoc").header("Authorization","Bearer cv").accept(media).contentType("application/json").content("{\"roundEtag\":\"r\"}"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.confirmationRequired").value(false)).andExpect(jsonPath("$.currentVersionId").value("72"));
    }
    @Test void historyPassesExactVersionAndPaging()throws Exception{
        when(service.lichSu(eq(7L),eq(8L),eq(9L),any())).thenReturn(new LichSu(List.of(),1,10,0));
        mvc.perform(get(group+"/phien?page=1&size=10").header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk());
        verify(service).lichSu(eq(7L),eq(8L),eq(9L),argThat(p->p[0]==1&&p[1]==10));
        when(service.phien(7,8,9,10)).thenThrow(new HocBongFailure(404,"NOT_FOUND"));
        mvc.perform(get(group+"/phien/10").header("Authorization","Bearer cv").accept(media)).andExpect(status().isNotFound());
    }
    @Test void fundCasMarkerDoesNotReclassifyOlderScopeTriggerErrors(){
        var advice=new HocBongErrors();var request=new org.springframework.mock.web.MockHttpServletRequest("PUT",group);
        var fund=advice.other(new java.sql.SQLException("FUND_VERSION_CONFLICT","S0001",51962),request);
        org.assertj.core.api.Assertions.assertThat(fund.getStatusCode().value()).isEqualTo(412);
        var old=advice.other(new java.sql.SQLException("Group hierarchy or cohort mismatch.","S0001",51962),request);
        org.assertj.core.api.Assertions.assertThat(old.getStatusCode().value()).isEqualTo(500);
    }
    @Test void groupMetadataRetainsNullableProgrammeTypeAndLabels()throws Exception{
        var programme=new pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.ChuongTrinh("10",null,"SYN",null,"21","8810");
        var group=new pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.Nhom("8",null,2088,"3",null,null,"4",null,null,"9","SYN Group",1,1,false,false,List.of(programme));
        when(service.danhSach(7)).thenReturn(new DanhSach("\"round\"","21",List.of(new ChiTietNhom(group,new Quy("1","21","8","9","0",null,true),"\"fund\""))));
        mvc.perform(get(base).header("Authorization","Bearer cv").accept(media)).andExpect(status().isOk())
            .andExpect(jsonPath("$.groups[0].group.programmes[0].programType").value(org.hamcrest.Matchers.nullValue()))
            .andExpect(jsonPath("$.groups[0].group.programmes[0].code").value(org.hamcrest.Matchers.nullValue()));
    }
}
