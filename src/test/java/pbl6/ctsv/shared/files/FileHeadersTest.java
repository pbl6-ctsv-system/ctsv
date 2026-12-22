package pbl6.ctsv.shared.files;

import jakarta.servlet.Filter;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

class FileHeadersTest {
    private final AuthAccess auth = mock(AuthAccess.class);
    private final FileService files = mock(FileService.class);
    private final MockMvc mvc = MockMvcBuilders.standaloneSetup(new FileController(auth, files))
            .setControllerAdvice(new FileErrors())
            .addFilters((Filter) (request, response, chain) -> {
                ((jakarta.servlet.http.HttpServletResponse) response).addHeader(HttpHeaders.VARY, "Origin");
                chain.doFilter(request, response);
            }).build();

    @Test
    void unauthenticatedDownloadKeepsLegacyProblemAndProtectedHeaders() throws Exception {
        mvc.perform(get("/api/ctsv/tep/1/noi-dung"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentType("application/problem+json"))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(jsonPath("$.errorCode").doesNotExist())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("private")))
                .andExpect(header().stringValues(HttpHeaders.VARY, hasItems("Origin", "Authorization")));
        verifyNoInteractions(files);
    }

    @Test
    void successfulDownloadProtectsBytesAndRetainsAttachmentDisposition() throws Exception {
        var actor = mock(AuthAccess.Principal.class);
        when(auth.verifyAccessToken("test-access")).thenReturn(actor);
        doAnswer(invocation -> {
            var path = Files.createTempFile("shared-file-header-", ".pdf");
            try {
                Files.write(path, new byte[] {1, 2, 3});
                FileService.PdfResponse output = invocation.getArgument(2);
                output.write(new FileMetadata.Stored(1, 2L, 3, "a".repeat(64), "test.pdf",
                        "available", "stub", "asset", "raw", "authenticated", false), path);
            } finally {
                Files.delete(path);
            }
            return null;
        }).when(files).download(eq(actor), eq(1L), any());
        mvc.perform(get("/api/ctsv/tep/1/noi-dung").header(HttpHeaders.AUTHORIZATION, "Bearer test-access"))
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/pdf"))
                .andExpect(content().bytes(new byte[] {1, 2, 3}))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION, org.hamcrest.Matchers.startsWith("attachment;")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Content-Security-Policy", "sandbox"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(header().stringValues(HttpHeaders.VARY, hasItems("Origin", "Authorization")));
    }
}
