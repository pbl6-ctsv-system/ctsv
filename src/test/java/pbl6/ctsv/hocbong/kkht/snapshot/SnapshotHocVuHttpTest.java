package pbl6.ctsv.hocbong.kkht.snapshot;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.snapshot.controller.SnapshotHocVuController;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.SnapshotHocVuDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.SnapshotHocVuService;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.*;
import pbl6.ctsv.hocbong.web.*;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real MVC/access, mocked Auth/Foundation/transaction/application service; not SQL evidence. */
class SnapshotHocVuHttpTest {
    final AuthAccess auth=mock(AuthAccess.class);final FoundationAccess identities=mock(FoundationAccess.class);
    final FoundationRoleAccess roles=mock(FoundationRoleAccess.class);final PlatformTransactionManager manager=mock(PlatformTransactionManager.class);
    final SnapshotHocVuService service=mock(SnapshotHocVuService.class);MockMvc mvc;
    final String path="/api/ctsv/hoc-bong/kkht/dot-xet/7/snapshot-hoc-vu",tag="\"roundTag\"";
    final UUID key=UUID.fromString("02a2c1e4-a8a3-4342-b4b4-11d1b0da17f0");
    final Header header=new Header("9007199254740993","7","10","21","17","12",1,"A".repeat(43),"B".repeat(43),"C".repeat(43),"READY",2,3,1,"2026-12-01T00:00Z","\"newRoundTag\"");
    @BeforeEach void setup(){
        for(String token:List.of("cv","student","admin")){
            var principal=new AuthAccess.Principal(token,UUID.randomUUID(),0);when(auth.verifyAccessToken(token)).thenReturn(principal);
            when(identities.identify(principal,true)).thenReturn(new FoundationAccess.Identity(token.equals("cv")?301:302,null,principal));
        }
        when(roles.findActiveGlobalRole(301,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(roles.findActiveGlobalRole(302,"HOC_BONG","hoc_bong_chuyen_vien")).thenReturn(Optional.empty());
        when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
        mvc=MockMvcBuilders.standaloneSetup(new SnapshotHocVuController(auth,new HocBongAccess(manager,identities,roles),new ObjectMapper(),service))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
    }
    @Test void createsAndReplaysWithHeaderAndNoStore() throws Exception {
        for(boolean replay:List.of(false,true)){
            when(service.chup(eq(7L),eq(tag),eq(key),any())).thenReturn(new Created(header,replay));
            mvc.perform(post(path).header("Authorization","Bearer cv").header("If-Match",tag).header("Idempotency-Key",key.toString()).contentType("application/json").content("{}"))
                .andExpect(status().is(replay?200:201)).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("Location",path+"/9007199254740993")).andExpect(jsonPath("$.id").value("9007199254740993"))
                .andExpect(jsonPath("$.roundEtag").value("\"newRoundTag\"")).andExpect(jsonPath("$.notAssessedCount").value(1));
        }
    }
    @Test void anonymousFailsBeforeAnyLookup() throws Exception {mvc.perform(post(path).content("bad")).andExpect(status().isUnauthorized());verifyNoInteractions(service,identities);}
    @ParameterizedTest @ValueSource(strings={"student","admin"}) void capabilityPrecedesMalformedIdsAndBody(String token) throws Exception {
        mvc.perform(post(path.replace("/7/","/bad/")).header("Authorization","Bearer "+token).content("bad")).andExpect(status().isForbidden());verifyNoInteractions(service);
    }
    @Test void rejectsClientDataDuplicateKeysUnknownQueryAndInvalidPage() throws Exception {
        for(String body:List.of("{\"actor\":1}","{\"x\":1,\"x\":2}","[]","{} {}"))mvc.perform(post(path).header("Authorization","Bearer cv").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(get(path+"/1/sinh-vien").header("Authorization","Bearer cv").queryParam("size","101")).andExpect(status().isBadRequest());
        mvc.perform(get(path+"/1/sinh-vien").header("Authorization","Bearer cv").queryParam("khongXet","1")).andExpect(status().isBadRequest());
        mvc.perform(get(path+"/1").header("Authorization","Bearer cv").queryParam("source","fake")).andExpect(status().isBadRequest());verifyNoInteractions(service);
    }
    @Test void returnsBoundedTypedValidationProblemWithoutSourceStack() throws Exception {
        when(service.chup(eq(7L),eq(tag),eq(key),any())).thenThrow(new DuLieuHocVuFailure(new HocVuSnapshotValidator.KetQua(List.of(),List.of(new HocVuSnapshotValidator.Loi("1","graduationEligible","MISSING_VALUE")),1)));
        mvc.perform(post(path).header("Authorization","Bearer cv").header("If-Match",tag).header("Idempotency-Key",key.toString()).contentType("application/json").content("{}"))
            .andExpect(status().isUnprocessableEntity()).andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(jsonPath("$.code").value("ACADEMIC_DATA_INCOMPLETE")).andExpect(jsonPath("$.errorCount").value(1)).andExpect(jsonPath("$.errors[0].field").value("graduationEligible"));
    }
    @Test void readsReceiptPagesAndNullsThroughWhitelistedRepresentation() throws Exception {
        when(service.receipt(eq(7L),eq(key),any())).thenReturn(header);
        mvc.perform(get(path+"/yeu-cau/"+key).header("Authorization","Bearer cv")).andExpect(status().isOk()).andExpect(jsonPath("$.id").value(header.id()));
        when(service.sinhVien(eq(7L),eq(1L),eq(true),any())).thenReturn(new Page<>(List.of(new SinhVien("1","SYN",null,"2","3",null,null,null,null,HocVuSnapshotValidator.KHONG_XET)),0,20,1));
        mvc.perform(get(path+"/1/sinh-vien").header("Authorization","Bearer cv").queryParam("khongXet","true"))
            .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].academicAverage").isEmpty()).andExpect(jsonPath("$.items[0].notAssessedReason").value(HocVuSnapshotValidator.KHONG_XET));
    }
    @Test void springWiresControllerUsingExistingObjectMapperBean(){
        try(var context=new org.springframework.context.annotation.AnnotationConfigApplicationContext()){
            context.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true")));
            context.registerBean(AuthAccess.class,()->auth);context.registerBean(HocBongAccess.class,()->new HocBongAccess(manager,identities,roles));
            context.registerBean(SnapshotHocVuService.class,()->service);context.registerBean(ObjectMapper.class,()->new ObjectMapper());
            context.register(SnapshotHocVuController.class);context.refresh();assertThat(context.getBean(SnapshotHocVuController.class)).isNotNull();
        }
    }
}
