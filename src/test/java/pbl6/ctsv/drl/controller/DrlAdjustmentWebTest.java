package pbl6.ctsv.drl.controller;

import jakarta.servlet.MultipartConfigElement;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import pbl6.ctsv.drl.config.DrlAdjustmentConfiguration;
import pbl6.ctsv.drl.dto.adjustment.DrlAdjustmentResponse.*;
import pbl6.ctsv.drl.exception.DrlPathErrorResolver;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Command;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Target;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.shared.files.ManagedFiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DrlAdjustmentWebTest {
    private static final String ROOT = "/api/ctsv/drl/quan-ly/dot/7/lop/8";
    private static final String BALLOT = ROOT + "/phieu/9";
    private static final String KEY = UUID.randomUUID().toString();
    private static final String IDENTITY = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;
    private final UserIdentity actor = new UserIdentity(11, null, 42L);
    private final DrlAdjustmentService service = mock(DrlAdjustmentService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new DrlAdjustmentController(service))
            .setControllerAdvice(new DrlProblemAdvice()).build();

    @Test
    void lookupRequiresGrantBeforeParsingFilters() throws Exception {
        String path = "/api/ctsv/drl/quan-ly/dot/7/phieu-dieu-chinh";
        mvc.perform(get(path).requestAttr(IDENTITY, actor).param("adjusted", "yes"))
                .andExpect(status().isBadRequest());
        verify(service).requireLookupPermission(11);
        doThrow(DrlProblem.publicFailure(403, "PERMISSION_DENIED")).when(service).requireLookupPermission(11);
        mvc.perform(get(path).requestAttr(IDENTITY, actor).param("classRoundId", "bad"))
                .andExpect(status().isForbidden());
    }

    @Test
    void correctionReturnsOriginalReceiptAndReplayHeader() throws Exception {
        var entry = new Entry("12", "9", 2, "0.0", "0.0", "Kém", "Kém", "Lý do",
                "9007199254740993", "11", "2026-12-23T12:00:00Z", List.of("downloadPdf"));
        var command = new Command("0", "Lý do", 9007199254740993L, true, UUID.fromString(KEY));
        when(service.save(11, new Target(7, 8, 9), command)).thenReturn(new Receipt(entry, true));
        mvc.perform(post(BALLOT + "/dinh-chinh").requestAttr(IDENTITY, actor).header("Idempotency-Key", KEY)
                        .contentType("application/json").content("""
                                {"officeTotal":"0","reason":"Lý do","supportingFileId":"9007199254740993"}
                                """))
                .andExpect(status().isOk()).andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(jsonPath("$.supportingFileId").value("9007199254740993"))
                .andExpect(jsonPath("$.finalScore").value("0.0"));
    }

    @Test
    void permissionPrecedesInvalidBody() throws Exception {
        doThrow(DrlProblem.publicFailure(403, "PERMISSION_DENIED")).when(service).requirePermission(11, true);
        mvc.perform(post(BALLOT + "/dieu-chinh").requestAttr(IDENTITY, actor))
                .andExpect(status().isForbidden());
        verify(service, never()).save(anyLong(), any(), any());
    }

    @Test
    void rejectsClientRevisionAndNumericId() throws Exception {
        for (String body : List.of("{\"supportingFileId\":7}", "{\"supportingFileId\":\"7\",\"expectedAdjustmentNumber\":2}")) {
            mvc.perform(post(BALLOT + "/dieu-chinh").requestAttr(IDENTITY, actor).header("Idempotency-Key", KEY)
                    .contentType("application/json").content(body)).andExpect(status().isBadRequest());
        }
        verify(service, never()).save(anyLong(), any(), any());
    }

    @Test
    void downloadAlwaysUsesProtectedAttachment() throws Exception {
        when(service.download(11, new Target(7, 8, 9), 12))
                .thenReturn(new ManagedFiles.Pdf(12, "group.pdf", "a".repeat(64), new byte[]{1, 2}));
        mvc.perform(get(BALLOT + "/to-trinh/12").requestAttr(IDENTITY, actor))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"to-trinh.pdf\""))
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"));
    }

    @Test
    void rejectsWrongMimeOrMultipleParts() throws Exception {
        when(service.upload(anyLong(), anyLong(), anyLong(), any(), any())).thenAnswer(call -> {
            call.<Supplier<?>>getArgument(4).get();
            throw new AssertionError("Invalid upload reached storage");
        });
        var pdf = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{1});
        var text = new MockMultipartFile("file", "a.pdf", "text/plain", new byte[]{1});
        mvc.perform(multipart(ROOT + "/to-trinh").file(text).requestAttr(IDENTITY, actor)
                .header("Idempotency-Key", KEY)).andExpect(status().isBadRequest());
        mvc.perform(multipart(ROOT + "/to-trinh").file(pdf).file(pdf).requestAttr(IDENTITY, actor)
                .header("Idempotency-Key", KEY)).andExpect(status().isBadRequest());
    }

    @Test
    void rejectsUnexpectedMultipartParameters() throws Exception {
        when(service.upload(anyLong(), anyLong(), anyLong(), any(), any())).thenAnswer(call -> {
            call.<Supplier<?>>getArgument(4).get();
            throw new AssertionError("Unexpected parameter reached storage");
        });
        var pdf = new MockMultipartFile("file", "a.pdf", "application/pdf", new byte[]{'%', 'P', 'D', 'F'});
        mvc.perform(multipart(ROOT + "/to-trinh").file(pdf).param("extra", "1")
                .requestAttr(IDENTITY, actor).header("Idempotency-Key", KEY))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
    }

    @Test
    void translatesMaxUploadSizeExceededTo413InAdviceAndPathResolver() throws Exception {
        when(service.upload(anyLong(), anyLong(), anyLong(), any(), any()))
                .thenThrow(new MaxUploadSizeExceededException(10_000_000));
        var pdf = new MockMultipartFile("file", "big.pdf", "application/pdf", new byte[]{'%', 'P', 'D', 'F'});
        mvc.perform(multipart(ROOT + "/to-trinh").file(pdf).requestAttr(IDENTITY, actor)
                .header("Idempotency-Key", KEY))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("Vary", "Authorization"))
                .andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));

        var resolver = new DrlPathErrorResolver(new StaticListableBeanFactory().getBeanProvider(com.fasterxml.jackson.databind.ObjectMapper.class));
        var req = new MockHttpServletRequest("POST", ROOT + "/to-trinh");
        var res = new MockHttpServletResponse();
        var resolved = resolver.resolveException(req, res, null, new MaxUploadSizeExceededException(10_000_000));
        assertThat(resolved).isNotNull();
        assertThat(res.getStatus()).isEqualTo(413);
        assertThat(res.getContentType()).contains("application/problem+json");
        assertThat(res.getHeader("Cache-Control")).isEqualTo("no-store, private");
        assertThat(res.getHeader("Vary")).contains("Authorization");
        assertThat(res.getContentAsString()).contains("\"errorCode\":\"PAYLOAD_TOO_LARGE\"");
    }

    @Test
    void providesMultipartConfigElementFor10MbUploadWhenMissing() {
        try (var ctx = new AnnotationConfigApplicationContext()) {
            ctx.getEnvironment().getSystemProperties();
            org.springframework.boot.test.util.TestPropertyValues.of(
                    "ctsv.auth.enabled=true", "ctsv.foundation.enabled=true").applyTo(ctx);
            ctx.registerBean(org.springframework.jdbc.core.JdbcTemplate.class, () -> mock(org.springframework.jdbc.core.JdbcTemplate.class));
            ctx.registerBean(pbl6.ctsv.drl.repository.review.DrlReviewRepository.class, () -> mock(pbl6.ctsv.drl.repository.review.DrlReviewRepository.class));
            ctx.registerBean(pbl6.ctsv.drl.repository.classroom.DrlClassRepository.class, () -> mock(pbl6.ctsv.drl.repository.classroom.DrlClassRepository.class));
            ctx.registerBean(pbl6.ctsv.drl.repository.form.DrlFormRepository.class, () -> mock(pbl6.ctsv.drl.repository.form.DrlFormRepository.class));
            ctx.registerBean(pbl6.ctsv.foundation.api.FoundationAuthzPort.class, () -> mock(pbl6.ctsv.foundation.api.FoundationAuthzPort.class));
            ctx.registerBean(pbl6.ctsv.foundation.api.StudentReferenceSource.class, () -> mock(pbl6.ctsv.foundation.api.StudentReferenceSource.class));
            ctx.registerBean(org.springframework.transaction.PlatformTransactionManager.class, () -> mock(org.springframework.transaction.PlatformTransactionManager.class));
            ctx.register(DrlAdjustmentConfiguration.class);
            ctx.refresh();
            var config = ctx.getBean(MultipartConfigElement.class);
            assertThat(config.getMaxFileSize()).isEqualTo(10_000_000L);
            assertThat(config.getMaxRequestSize()).isEqualTo(11_048_576L);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void oneServletUploadLimitRegardlessOfModuleRegistrationOrder(boolean drlFirst) {
        try (var ctx = new AnnotationConfigApplicationContext()) {
            org.springframework.boot.test.util.TestPropertyValues.of("ctsv.auth.enabled=true",
                    "ctsv.foundation.enabled=true", "ctsv.shcn.persistence.enabled=true").applyTo(ctx);
            // Resolve only the servlet limits, without starting unrelated persistence services.
            ctx.addBeanFactoryPostProcessor(factory -> {
                for (String name : factory.getBeanDefinitionNames()) {
                    factory.getBeanDefinition(name).setLazyInit(true);
                }
            });
            var drl = DrlAdjustmentConfiguration.class;
            var shcn = pbl6.ctsv.shcn.thongbaodot.config.ThongBaoDotConfiguration.class;
            ctx.register(drlFirst ? drl : shcn, drlFirst ? shcn : drl);
            ctx.refresh();
            assertThat(ctx.getBeansOfType(MultipartConfigElement.class)).hasSize(1);
            var config = ctx.getBean(MultipartConfigElement.class);
            assertThat(config.getMaxFileSize()).isEqualTo(10_000_000L);
            assertThat(config.getMaxRequestSize()).isEqualTo(11_048_576L);
        }
    }
}
