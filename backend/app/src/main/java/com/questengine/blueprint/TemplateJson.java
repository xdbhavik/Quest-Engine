package com.questengine.blueprint;

import com.fasterxml.jackson.core.JsonLocation;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonMappingException;
import com.fasterxml.jackson.databind.MapperFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.cfg.CoercionAction;
import com.fasterxml.jackson.databind.cfg.CoercionInputShape;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.type.LogicalType;
import java.io.IOException;

/**
 * Strict reading of the catalog's files: no unknown or repeated field, nothing after the value and no quiet conversion
 * between types. A file that is too large is refused before it is parsed.
 */
final class TemplateJson {

    private static final ObjectMapper JSON = mapper();

    private TemplateJson() {
    }

    static <T> T read(byte[] file, int maxBytes, Class<T> type) {
        if (file.length > maxBytes) {
            throw new TemplateException("the file is larger than " + maxBytes + " bytes");
        }
        try {
            T value = JSON.readValue(file, type);
            if (value == null) {
                throw new TemplateException("the file must hold a JSON object");
            }
            return value;
        } catch (JsonMappingException ex) {
            throw new TemplateException("not valid at " + ex.getPathReference() + where(ex.getLocation()) + ": "
                    + ex.getOriginalMessage());
        } catch (com.fasterxml.jackson.core.JsonProcessingException ex) {
            throw new TemplateException("not valid JSON" + where(ex.getLocation()) + ": " + ex.getOriginalMessage());
        } catch (IOException ex) {
            throw new TemplateException("cannot be read: " + ex.getMessage());
        }
    }

    private static String where(JsonLocation location) {
        return location == null ? "" : " (line " + location.getLineNr() + ")";
    }

    private static ObjectMapper mapper() {
        ObjectMapper mapper = JsonMapper.builder()
                .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .enable(DeserializationFeature.FAIL_ON_NUMBERS_FOR_ENUMS)
                .disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
                .disable(MapperFeature.ALLOW_COERCION_OF_SCALARS)
                .build();
        mapper.coercionConfigFor(LogicalType.Integer).setAcceptBlankAsEmpty(false);
        mapper.coercionConfigFor(LogicalType.Textual)
                .setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
                .setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail);
        return mapper;
    }
}
