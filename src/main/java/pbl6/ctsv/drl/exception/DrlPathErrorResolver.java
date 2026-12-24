package pbl6.ctsv.drl.exception;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;
import pbl6.ctsv.drl.exception.DrlProblem;

/**
 * Path-scoped fallback resolver for DRL 405/406 errors where no DRL controller method was invoked.
 * Registered strictly after {@link ExceptionHandlerExceptionResolver} so every other module's
 * {@code @ControllerAdvice} handles its own routes with zero interference; returns {@code null}
 * immediately for any non-{@code /api/ctsv/drl} path.
 */
@Component
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlPathErrorResolver implements HandlerExceptionResolver, WebMvcConfigurer {
    private static final Logger LOG = LoggerFactory.getLogger(DrlPathErrorResolver.class);

    private final ObjectMapper json;

    public DrlPathErrorResolver(ObjectProvider<ObjectMapper> jsonProvider) {
        this.json = jsonProvider.getIfAvailable(ObjectMapper::new);
    }

    @Override
    public void extendHandlerExceptionResolvers(List<HandlerExceptionResolver> resolvers) {
        int insertAt = 0;
        for (int i = 0; i < resolvers.size(); i++) {
            if (resolvers.get(i) instanceof ExceptionHandlerExceptionResolver) {
                insertAt = i + 1;
                break;
            }
        }
        resolvers.add(insertAt, this);
    }

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                         Object handler, Exception ex) {
        if (!DrlProblemAdvice.isDrlPath(request)) {
            return null;
        }
        DrlProblem problem;
        HttpHeaders extraHeaders = HttpHeaders.EMPTY;
        if (ex instanceof HttpRequestMethodNotSupportedException methodNotAllowed) {
            problem = DrlProblem.methodNotAllowed();
            extraHeaders = methodNotAllowed.getHeaders();
        } else if (ex instanceof HttpMediaTypeNotAcceptableException) {
            problem = DrlProblem.notAcceptable();
        } else if (ex instanceof MaxUploadSizeExceededException) {
            problem = DrlProblem.payloadTooLarge("Tờ trình vượt quá 10 MB.");
        } else {
            return null;
        }
        if (response.isCommitted()) {
            return new ModelAndView();
        }
        var body = DrlProblemAdvice.buildFields(problem, request);
        response.setStatus(problem.status().value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store, private");
        DrlProblemAdvice.ensureVaryAuthorization(response);
        extraHeaders.forEach((name, values) -> values.forEach(value -> response.addHeader(name, value)));
        try {
            json.writeValue(response.getWriter(), body);
            response.getWriter().flush();
        } catch (IOException writeError) {
            LOG.debug("Failed to write DRL path problem response: {}", writeError.getClass().getSimpleName());
        }
        return new ModelAndView();
    }
}
