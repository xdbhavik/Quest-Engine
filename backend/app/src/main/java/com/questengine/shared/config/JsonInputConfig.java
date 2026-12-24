package com.questengine.shared.config;

import com.fasterxml.jackson.databind.type.LogicalType;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The one strictness rule for request bodies that application.yml cannot express. */
@Configuration(proxyBeanMethods = false)
class JsonInputConfig {

    /** A blank string where a number belongs would otherwise be read as if the field were null. */
    @Bean
    Jackson2ObjectMapperBuilderCustomizer noBlankNumbers() {
        return builder -> builder.postConfigurer(mapper ->
                mapper.coercionConfigFor(LogicalType.Integer).setAcceptBlankAsEmpty(false));
    }
}
