package com.questengine.shared.config;

import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.type.LogicalType;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** The strictness rules for request bodies that application.yml cannot express. */
@Configuration(proxyBeanMethods = false)
class JsonInputConfig {

    /**
     * A blank string where a number belongs would otherwise be read as if the field were null, and a number or boolean
     * where a string belongs would be turned into text, such as a password of digits.
     */
    @Bean
    Jackson2ObjectMapperBuilderCustomizer noQuietConversions() {
        return builder -> builder.postConfigurer(mapper -> {
            mapper.coercionConfigFor(LogicalType.Integer).setAcceptBlankAsEmpty(false);
            mapper.coercionConfigFor(LogicalType.Textual)
                    .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                    .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        });
    }
}
