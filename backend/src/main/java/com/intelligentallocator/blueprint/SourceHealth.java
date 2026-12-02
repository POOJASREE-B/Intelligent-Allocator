package com.intelligentallocator.blueprint;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Keeps the reference links honest. Once a day (and a minute after start-up) every address is requested; an address that answers 404 or 410 is "gone"
 * and hidden. A timeout, a refusal or a server error proves nothing about the page, so those never hide a link. If the server has no internet
 * nothing is hidden and nothing breaks. Switch off with {@code app.sources.check-enabled=false}.
 */
@Component
public class SourceHealth {
    private static final Logger log = LoggerFactory.getLogger(SourceHealth.class);
    private final Map<String, Integer> lastStatus = new ConcurrentHashMap<>();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).followRedirects(HttpClient.Redirect.NORMAL).build();
    @Value("${app.sources.check-enabled:true}") private boolean enabled;
    @Autowired @Lazy private SourceLibrary library;

    public boolean isGone(String url) { Integer s = lastStatus.get(url); return s != null && (s == 404 || s == 410); }

    public Map<String, Integer> snapshot() { return Map.copyOf(lastStatus); }

    @Scheduled(initialDelay = 60_000, fixedDelay = 24 * 3_600_000L)
    public void checkAll() {
        if (!enabled) return;
        int gone = 0, ok = 0, unknown = 0;
        for (String url : library.allUrls()) {
            int status = probe(url);
            if (status > 0) lastStatus.put(url, status);
            if (status == 404 || status == 410) { gone++; log.warn("Reference link is gone ({}): {}", status, url); }
            else if (status > 0 && status < 400) ok++;
            else unknown++;
        }
        log.info("Reference links checked: {} reachable, {} gone, {} undecided", ok, gone, unknown);
    }

    private int probe(String url) {
        try {
            HttpResponse<Void> r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).method("HEAD", HttpRequest.BodyPublishers.noBody())
                .header("User-Agent", "IntelligentAllocator-link-check").build(), HttpResponse.BodyHandlers.discarding());
            if (r.statusCode() == 405 || r.statusCode() == 403 || r.statusCode() == 400) {
                r = http.send(HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(10)).GET().header("User-Agent", "IntelligentAllocator-link-check").build(), HttpResponse.BodyHandlers.discarding());
            }
            return r.statusCode();
        } catch (Exception e) {
            return -1;                 // no network, timeout, TLS trouble: says nothing about the page
        }
    }
}
