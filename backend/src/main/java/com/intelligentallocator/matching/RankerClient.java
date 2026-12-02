package com.intelligentallocator.matching;

import com.fasterxml.jackson.databind.JsonNode;
import com.intelligentallocator.config.AppProperties;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for the Flask recommender. Every failure (down, slow, bad answer) returns null so the caller can fall back; after a failure
 * the client stays quiet for {@link #COOL_OFF} so a dead service costs one timeout, not one per request.
 */
@Component
public class RankerClient {
    private static final Logger log = LoggerFactory.getLogger(RankerClient.class);
    static final Duration COOL_OFF = Duration.ofSeconds(15);

    private final RestClient http;
    private final RestClient trainHttp;
    private final boolean enabled;
    private final AtomicLong retryAfterMillis = new AtomicLong(0);

    public RankerClient(AppProperties props) {
        this.enabled = props.ranker().enabled();
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(Duration.ofMillis(Math.min(2000, props.ranker().timeoutMs())));
        factory.setReadTimeout(Duration.ofMillis(props.ranker().timeoutMs()));
        RestClient.Builder b = RestClient.builder().baseUrl(props.ranker().url().replaceAll("/+$", "")).requestFactory(factory);
        if (props.ranker().token() != null && !props.ranker().token().isBlank()) b.defaultHeader("X-Internal-Token", props.ranker().token());
        this.http = b.build();
        // Fitting and cross-validating a model takes longer than ranking a list, so training has its own, longer read timeout.
        SimpleClientHttpRequestFactory slow = new SimpleClientHttpRequestFactory();
        slow.setConnectTimeout(Duration.ofMillis(Math.min(2000, props.ranker().timeoutMs())));
        slow.setReadTimeout(Duration.ofSeconds(90));
        RestClient.Builder tb = RestClient.builder().baseUrl(props.ranker().url().replaceAll("/+$", "")).requestFactory(slow);
        if (props.ranker().token() != null && !props.ranker().token().isBlank()) tb.defaultHeader("X-Internal-Token", props.ranker().token());
        this.trainHttp = tb.build();
    }

    private boolean available() { return enabled && System.currentTimeMillis() >= retryAfterMillis.get(); }

    private void failed(String what, Exception e) {
        retryAfterMillis.set(System.currentTimeMillis() + COOL_OFF.toMillis());
        log.warn("recommender {} failed ({}); using the built-in fallback for {} s", what, e.getMessage(), COOL_OFF.toSeconds());
    }

    /** POST /v1/rank. @return the parsed answer or null when the service could not be used */
    public JsonNode rank(Map<String, Object> payload) {
        if (!available()) return null;
        try {
            JsonNode answer = http.post().uri("/v1/rank").contentType(MediaType.APPLICATION_JSON).body(payload).retrieve().body(JsonNode.class);
            if (answer == null || !answer.has("results") || !answer.path("results").isArray()) throw new IllegalStateException("unexpected answer");
            return answer;
        } catch (Exception e) {
            failed("rank", e);
            return null;
        }
    }

    /** POST /v1/train: fit the learned layer from outcomes. @return {model, report} or null when the service could not be used (no cool-off: training is rare) */
    public JsonNode train(Map<String, Object> payload) {
        if (!enabled) return null;
        try {
            JsonNode answer = trainHttp.post().uri("/v1/train").contentType(MediaType.APPLICATION_JSON).body(payload).retrieve().body(JsonNode.class);
            if (answer == null || !answer.has("report")) throw new IllegalStateException("unexpected answer");
            return answer;
        } catch (Exception e) {
            log.warn("recommender training failed ({})", e.getMessage());
            return null;
        }
    }

    /** GET /v1/model: the model card. @return null when the service could not be used */
    public JsonNode modelCard() {
        if (!available()) return null;
        try {
            return http.get().uri("/v1/model").retrieve().body(JsonNode.class);
        } catch (Exception e) {
            failed("model card", e);
            return null;
        }
    }
}
