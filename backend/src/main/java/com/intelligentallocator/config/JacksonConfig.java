package com.intelligentallocator.config;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationContext;
import com.fasterxml.jackson.databind.deser.std.StdDeserializer;
import com.fasterxml.jackson.databind.deser.std.StringDeserializer;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.intelligentallocator.util.TextNorm;
import java.io.IOException;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Every text value in every request body is cleaned (NFC, no control / zero-width / bidi-override characters) before validation. */
@Configuration
public class JacksonConfig {
    @Bean
    SimpleModule cleanStringsModule() {
        SimpleModule module = new SimpleModule("clean-strings");
        module.addDeserializer(String.class, new StdDeserializer<String>(String.class) {
            @Override
            public String deserialize(JsonParser p, DeserializationContext ctxt) throws IOException {
                return TextNorm.clean(StringDeserializer.instance.deserialize(p, ctxt));
            }
        });
        return module;
    }
}
