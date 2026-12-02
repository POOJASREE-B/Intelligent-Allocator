package com.intelligentallocator.config;

import com.intelligentallocator.util.ClientInfo;
import jakarta.annotation.PostConstruct;
import org.springframework.stereotype.Component;

@Component
public class ClientInfoConfig {
    private final AppProperties props;
    public ClientInfoConfig(AppProperties props) { this.props = props; }
    @PostConstruct void init() { ClientInfo.configure(props.trustedProxy()); }
}
