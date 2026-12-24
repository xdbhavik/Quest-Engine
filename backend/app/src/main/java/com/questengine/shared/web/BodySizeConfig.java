package com.questengine.shared.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.questengine.shared.config.QuestEngineProperties;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;

@Configuration(proxyBeanMethods = false)
class BodySizeConfig {

    /** Right after the request ID, so that a refusal carries it, and before anything reads a body. */
    @Bean
    FilterRegistrationBean<BodySizeFilter> bodySizeFilter(QuestEngineProperties properties, ObjectMapper json) {
        FilterRegistrationBean<BodySizeFilter> registration =
                new FilterRegistrationBean<>(new BodySizeFilter(properties, json));
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 1);
        return registration;
    }
}
