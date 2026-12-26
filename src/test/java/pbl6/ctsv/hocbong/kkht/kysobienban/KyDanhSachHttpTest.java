package pbl6.ctsv.hocbong.kkht.kysobienban;

import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class KyDanhSachHttpTest {
    KyDanhSachService facade;KyBienBanService engine;AuthAccess auth;MockMvc mvc;
    @BeforeEach void setup(){
        engine=mock(KyBienBanService.class);facade=mock(KyDanhSachService.class,withSettings().useConstructor(engine,null,null,null,null,null,null,null).defaultAnswer(RETURNS_DEFAULTS));
        auth=mock(AuthAccess.class);when(auth.verifyAccessToken("token")).thenReturn(new AuthAccess.Principal("SYN",UUID.randomUUID(),0));
        mvc=MockMvcBuilders.standaloneSetup(new KyDanhSachController(facade,auth,new ObjectMapper())).setControllerAdvice(new HocBongErrors()).build();
    }
    @Test void listUsesTwoStepMediaAndExistingReadEngine()throws Exception{
        when(engine.listFiltered(any(),any())).thenReturn(new KyBienBanDtos.Page(List.of(),0,20,0));
        mvc.perform(get("/api/ctsv/hoc-bong/kkht/ky-danh-sach").header("Authorization","Bearer token").accept(KyDanhSachService.MEDIA)).andExpect(status().isOk()).andExpect(content().contentType(KyDanhSachService.MEDIA));
        verify(engine).listFiltered(any(),any());
    }
    @Test void completionIsRoutedToTheBusinessGate()throws Exception{
        when(facade.completion(any(),any())).thenReturn(new KyDanhSachService.Completion("8",false,false,false,null,"\"hb-awards-8-new-AAAAAAAAAAA\""));
        mvc.perform(get("/api/ctsv/hoc-bong/kkht/ky-danh-sach/8/hoan-tat").header("Authorization","Bearer token").accept(KyDanhSachService.MEDIA)).andExpect(status().isOk()).andExpect(jsonPath("$.canUpload").value(false));
    }
    @Test void publicPublicationRouteNeverReadsAnUnpublishedSigningDossier()throws Exception{
        var controller=new KetQuaCongBoController(facade,auth);var publicMvc=MockMvcBuilders.standaloneSetup(controller).setControllerAdvice(new HocBongErrors()).build();
        when(facade.publishedFilteredList(any(),any())).thenReturn(new KyDanhSachService.PublishedPage(List.of(),0,20,0));
        publicMvc.perform(get("/api/ctsv/hoc-bong/kkht/ket-qua-cong-bo").header("Authorization","Bearer token").accept(KyDanhSachService.MEDIA)).andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
        verifyNoInteractions(engine);
    }
    @Test void publishedListParsesOptionalYearAndLiteralSearchButRejectsDuplicateOrFakeState()throws Exception{
        var publicMvc=MockMvcBuilders.standaloneSetup(new KetQuaCongBoController(facade,auth)).setControllerAdvice(new HocBongErrors()).build();
        when(facade.publishedFilteredList(any(),any())).thenAnswer(i->{
            java.util.function.Supplier<KyDanhSachService.PublishedQuery> parse=i.getArgument(1);var query=parse.get();
            assertThat(query.academicYear()).isEqualTo("2026-2027");assertThat(query.q()).isEqualTo("NITORI");
            return new KyDanhSachService.PublishedPage(List.of(),0,20,0);
        });
        String path="/api/ctsv/hoc-bong/kkht/ket-qua-cong-bo";
        publicMvc.perform(get(path+"?academicYear=2026-2027&q=NITORI").header("Authorization","Bearer token").accept(KyDanhSachService.MEDIA)).andExpect(status().isOk());
        for(String query:List.of("academicYear=2026-2028","academicYear=2026-2027&academicYear=2026-2027","state=completed"))
            publicMvc.perform(get(path+"?"+query).header("Authorization","Bearer token").accept(KyDanhSachService.MEDIA)).andExpect(status().isBadRequest());
        verifyNoInteractions(engine);
    }
    private KyBienBanDtos.Detail detail(){return new KyBienBanDtos.Detail("8","1","2","Round",null,"TEST","unprepared","\"hb-awards-8-new-AAAAAAAAAAA\"",1,false,false,false,true,null,null,List.of());}
    @Test void mutationParsersAcceptMultipartAndJsonBodies()throws Exception{
        when(facade.upload(any(),any())).thenAnswer(i->{java.util.function.Supplier<KyDanhSachService.Upload> parse=i.getArgument(1);assertThat(parse.get().request().getInputStream().readAllBytes()).isNotEmpty();return detail();});
        when(facade.publish(any(),any())).thenAnswer(i->{java.util.function.Supplier<KyDanhSachService.Publish> parse=i.getArgument(1);assertThat(parse.get().review()).isEqualTo(8);return new KyDanhSachService.Publication("9","8","Round","2026-12-24T00:00:00Z",new KyBienBanDtos.File("10","final.pdf","a".repeat(64)));});
        when(facade.bindStored(any(),any())).thenAnswer(i->{java.util.function.Supplier<KyDanhSachService.Publish> parse=i.getArgument(1);assertThat(parse.get().review()).isEqualTo(8);return detail();});
        String path="/api/ctsv/hoc-bong/kkht/ky-danh-sach/8/";
        mvc.perform(post(path+"tai-len").header("Authorization","Bearer token").header("Idempotency-Key",UUID.randomUUID()).header("If-Match",detail().etag()).accept(KyDanhSachService.MEDIA).contentType("multipart/form-data;boundary=SYN").content("--SYN\r\nContent-Disposition: form-data; name=\"file\"; filename=\"final.pdf\"\r\nContent-Type: application/pdf\r\n\r\n%PDF-1.4\r\n--SYN--\r\n")).andExpect(status().isOk());
        for(String action:List.of("cong-bo","gan-tep-da-tai"))mvc.perform(post(path+action).header("Authorization","Bearer token").header("Idempotency-Key",UUID.randomUUID()).header("If-Match",detail().etag()).accept(KyDanhSachService.MEDIA).contentType("application/json").content("{}")).andExpect(status().isOk());
    }
}
