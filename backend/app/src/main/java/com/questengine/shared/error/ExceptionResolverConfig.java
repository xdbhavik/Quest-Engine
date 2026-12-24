package com.questengine.shared.error;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcRegistrations;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.ModelAndView;
import org.springframework.web.servlet.mvc.method.annotation.ExceptionHandlerExceptionResolver;

/**
 * Spring looks for a client disconnect by lowercasing the message of every exception it resolves. Messages here can
 * quote the request, such as a rejected value or an unknown field name, and lowercasing some text takes quadratic time.
 * So only an {@link IOException}, which is what a disconnect is, goes through that check.
 */
@Configuration(proxyBeanMethods = false)
class ExceptionResolverConfig implements WebMvcRegistrations {

    @Override
    public ExceptionHandlerExceptionResolver getExceptionHandlerExceptionResolver() {
        return new ExceptionHandlerExceptionResolver() {
            @Override
            public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                    Object handler, Exception ex) {
                if (ex instanceof IOException) {
                    return super.resolveException(request, response, handler, ex);
                }
                if (!shouldApplyTo(request, handler)) {
                    return null;
                }
                prepareResponse(ex, response);
                return doResolveException(request, response, handler, ex);
            }
        };
    }
}
