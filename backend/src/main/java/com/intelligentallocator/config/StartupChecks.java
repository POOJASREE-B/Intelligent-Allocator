package com.intelligentallocator.config;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/** In production the application refuses to start with unsafe settings, instead of running with them. */
@Component
@Order(0)
public class StartupChecks implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(StartupChecks.class);
    private final AppProperties props;
    private final String datasourceUrl;
    private final String datasourcePassword;

    public StartupChecks(AppProperties props, @Value("${spring.datasource.url}") String datasourceUrl, @Value("${spring.datasource.password:}") String datasourcePassword) {
        this.props = props;
        this.datasourceUrl = datasourceUrl;
        this.datasourcePassword = datasourcePassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!props.isProduction()) return;
        List<String> problems = props.productionProblems(datasourceUrl, datasourcePassword);
        if (!problems.isEmpty()) {
            problems.forEach(p -> log.error("Unsafe production setting: {}", p));
            throw new IllegalStateException("Refusing to start in production: " + String.join("; ", problems));
        }
    }
}
