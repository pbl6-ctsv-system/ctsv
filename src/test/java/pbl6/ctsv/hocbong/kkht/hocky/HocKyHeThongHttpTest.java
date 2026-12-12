package pbl6.ctsv.hocbong.kkht.hocky;

import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.web.servlet.*;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.*;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.hocky.controller.HocKyHeThongController;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real controller/access/reader, Auth/Foundation/transaction-manager doubles; not SQL evidence. */
class HocKyHeThongHttpTest {
    final AuthAccess auth = mock(AuthAccess.class);
    final FoundationAccess identities = mock(FoundationAccess.class);
    final FoundationRoleAccess roles = mock(FoundationRoleAccess.class);
    final PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    final AcademicSemesterSource source = mock(AcademicSemesterSource.class);
    final String base = "/api/ctsv/hoc-bong/hoc-ky";
    MockMvc mvc;
    @BeforeEach void setup() {
        for (String token : List.of("cv", "student")) {
            var principal = new AuthAccess.Principal(token, UUID.randomUUID(), 0);
            when(auth.verifyAccessToken(token)).thenReturn(principal);
            when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(
                    token.equals("cv") ? 301 : 302, null, principal));
        }
        when(roles.findActiveGlobalRole(301, "HOC_BONG", "cv_ctsv"))
                .thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
        when(tx.getTransaction(any())).thenAnswer(call -> {
            var definition = call.getArgument(0, TransactionDefinition.class);
            assertThat(definition.isReadOnly()).isTrue();
            assertThat(definition.getIsolationLevel()).isEqualTo(TransactionDefinition.ISOLATION_SERIALIZABLE);
            return new SimpleTransactionStatus();
        });
        var service = new HocKyHeThongService(source, Clock.fixed(Instant.parse("2026-12-02T03:00:00Z"), ZoneOffset.UTC));
        mvc = MockMvcBuilders.standaloneSetup(new HocKyHeThongController(auth,
                        new HocBongAccess(tx, identities, roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles)), service))
                .setControllerAdvice(new HocBongErrors(), new HocBongErrors.MethodErrors()).build();
    }
    @Test void exposesOnlyCanonicalIdentityAndWhitelist() throws Exception {
        when(source.findById(21)).thenReturn(Optional.of(new AcademicSemesterSource.Semester(
                21, "2610", "SYN", null, LocalDate.of(2026, 9, 1), null, "unverified", true, new byte[8])));
        mvc.perform(get(base + "/21").header("Authorization", "Bearer cv"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.id").value("21"))
                .andExpect(jsonPath("$.sourceSemesterId").doesNotExist())
                .andExpect(jsonPath("$.scholarshipSemesterId").doesNotExist())
                .andExpect(jsonPath("$.version").doesNotExist());
    }
    @Test void permitsEmptyListWithoutInventingData() throws Exception {
        when(source.findPage(null, 0, 20)).thenReturn(new AcademicSemesterSource.Page(List.of(), 0, 20, 0));
        mvc.perform(get(base).header("Authorization", "Bearer cv"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totalElements").value(0));
    }
    @Test void defaultLiteralRouteDoesNotBecomeAnId() throws Exception {
        when(source.findStartedPage(any(), eq(0), eq(100))).thenReturn(new AcademicSemesterSource.Page(List.of(), 0, 100, 0));
        mvc.perform(get(base + "/mac-dinh").header("Authorization", "Bearer cv"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.reason").value("NO_ELIGIBLE_SEMESTER"));
    }
    @Test void missingAuthAndForbiddenPrecedeBusinessValidation() throws Exception {
        mvc.perform(get(base + "/invalid")).andExpect(status().isUnauthorized());
        mvc.perform(get(base + "/invalid").header("Authorization", "Bearer student"))
                .andExpect(status().isForbidden());
        verifyNoInteractions(source);
    }
    @Test void rejectsUnknownDuplicateQueryAndBodyBeforeSource() throws Exception {
        for (var path : List.of(base + "?semesterId=7", base + "?page=0&page=1", base + "/0"))
            mvc.perform(get(path).header("Authorization", "Bearer cv")).andExpect(status().isBadRequest());
        mvc.perform(get(base).header("Authorization", "Bearer cv").content("{}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(source);
    }
    @Test void preservesMissingAndInfrastructureProblems() throws Exception {
        when(source.findById(7)).thenReturn(Optional.empty());
        mvc.perform(get(base + "/7").header("Authorization", "Bearer cv"))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("NOT_FOUND"));
        when(source.findById(8)).thenThrow(new FoundationAccess.Failure(503, "DEPENDENCY_UNAVAILABLE", "source"));
        mvc.perform(get(base + "/8").header("Authorization", "Bearer cv"))
                .andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.code").value("DEPENDENCY_UNAVAILABLE"));
    }
}
