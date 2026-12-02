package com.intelligentallocator.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.intelligentallocator.domain.Allocation;
import com.intelligentallocator.domain.AllocationStatus;
import com.intelligentallocator.domain.RankerModelRow;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.matching.RankerClient;
import com.intelligentallocator.repository.AllocationRepository;
import com.intelligentallocator.repository.RankerModelRepository;
import com.intelligentallocator.security.AuthUser;
import jakarta.annotation.PreDestroy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The learned layer of the ranker. The Flask service does the statistics ({@code recommender/ranker/learned.py}); this class owns the data:
 * it collects the accept / decline outcomes, stores each trained model, and hands the adopted one (if any) to every ranking request.
 *
 * <p>A model is adopted only when the recommender's own validation says so (held-out log-loss beats the base rate, and held-out AUC is not
 * worse than the design priors). Until then, and whenever the recommender cannot be reached, the fixed weights in weights.json rank people.
 */
@Service
public class RankerModelService {
    private static final Logger log = LoggerFactory.getLogger(RankerModelService.class);
    public static final int MIN_OUTCOMES = 20;
    public static final int RETRAIN_EVERY = 10;
    static final int MAX_ROWS = 50_000;
    static final int MIN_KNOWN_FEATURES = 5;
    /** The 15 measurements, in the recommender's order. Snapshots from the built-in fallback ranker carry other names and are skipped. */
    public static final Set<String> FEATURES = Set.of("must_exact", "must_related", "must_missing", "nice_exact", "nice_related", "level_shortfall", "undocumented",
        "text_norm", "text_raw", "headline_match", "experience_fit", "skill_depth", "availability_fit", "utilization", "start_delay");
    private static final Set<AllocationStatus> DECIDED = Set.of(AllocationStatus.ACCEPTED, AllocationStatus.COMPLETED, AllocationStatus.DECLINED);

    private final RankerModelRepository models;
    private final AllocationRepository allocations;
    private final RankerClient ranker;
    private final TransactionTemplate tx;
    private final AuditService audit;
    private final ObjectMapper mapper;
    private final AtomicBoolean training = new AtomicBoolean(false);
    private final ExecutorService background = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ranker-retrain");
        t.setDaemon(true);
        return t;
    });

    public RankerModelService(RankerModelRepository models, AllocationRepository allocations, RankerClient ranker, TransactionTemplate tx, AuditService audit, ObjectMapper mapper) {
        this.models = models;
        this.allocations = allocations;
        this.ranker = ranker;
        this.tx = tx;
        this.audit = audit;
        this.mapper = mapper;
    }

    @PreDestroy void shutdown() { background.shutdownNow(); }

    // ----------------------------------------------------------------------------------------------- what ranks people right now
    /** The model to send with a ranking request, or null (the recommender then uses the design priors). Never the report, only the numbers. */
    public Map<String, Object> modelForRanking() {
        try {
            RankerModelRow row = models.findFirstByActiveTrueOrderByIdDesc().orElse(null);
            if (row == null || !row.isSelected()) return null;
            Map<String, Object> p = row.getPayload();
            Map<String, Object> out = new LinkedHashMap<>();
            for (String k : List.of("names", "mean", "scale", "coef", "intercept")) out.put(k, p.get(k));
            Map<String, Object> meta = new LinkedHashMap<>();
            Object m = p.get("meta");
            if (m instanceof Map<?, ?> mm) for (String k : List.of("selected", "source", "n_outcomes", "trained_at")) if (mm.containsKey(k)) meta.put(k, mm.get(k));
            out.put("meta", meta);
            return out;
        } catch (RuntimeException e) {
            log.warn("could not read the learned ranking model; the design priors will rank this list", e);
            return null;
        }
    }

    /** For the "How ranking works" card: what was learned, the evidence, and the decision - including a decision NOT to adopt. */
    public Map<String, Object> learningStatus() {
        Map<String, Object> out = new LinkedHashMap<>();
        long decided = allocations.countByStatusIn(DECIDED);
        out.put("outcomes", decided);
        out.put("needed", MIN_OUTCOMES);
        RankerModelRow row = models.findFirstByActiveTrueOrderByIdDesc().orElse(null);
        if (row == null) {
            out.put("status", decided >= MIN_OUTCOMES ? "ready_to_train" : "waiting_for_outcomes");
            return out;
        }
        out.put("status", row.isSelected() ? "adopted" : "not_adopted");
        out.put("trained_at", row.getCreatedAt() == null ? null : row.getCreatedAt().toString());
        out.put("outcomes_used", row.getOutcomes());
        Object meta = row.getPayload().get("meta");
        if (meta instanceof Map<?, ?> mm && mm.get("report") != null) out.put("report", mm.get("report"));
        return out;
    }

    /** The model's weights and per-feature scale, for the card (only when adopted). */
    public Map<String, Object> adoptedFeatures() {
        RankerModelRow row = models.findFirstByActiveTrueOrderByIdDesc().orElse(null);
        if (row == null || !row.isSelected()) return null;
        Map<String, Object> p = row.getPayload();
        List<?> names = (List<?>) p.get("names"), coef = (List<?>) p.get("coef"), mean = (List<?>) p.get("mean"), scale = (List<?>) p.get("scale");
        Map<String, Object> features = new LinkedHashMap<>();
        for (int i = 0; i < names.size(); i++) {
            Map<String, Object> f = new LinkedHashMap<>();
            f.put("weight", round(((Number) coef.get(i)).doubleValue()));
            f.put("mean", round(((Number) mean.get(i)).doubleValue()));
            f.put("scale", round(((Number) scale.get(i)).doubleValue()));
            features.put(String.valueOf(names.get(i)), f);
        }
        return features;
    }

    private static double round(double v) { return Math.round(v * 10000.0) / 10000.0; }

    // ----------------------------------------------------------------------------------------------- training
    /** The training set: one row per decided request that kept its measurement snapshot. Declined = 0, accepted or completed = 1. */
    List<Map<String, Object>> collectRows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<Allocation> decided = tx.execute(s -> new ArrayList<>(allocations.findByStatusIn(DECIDED)));
        if (decided == null) return rows;
        for (Allocation a : decided) {
            if (rows.size() >= MAX_ROWS) break;
            Map<String, Object> snapshot = a.getExplanation();
            Object f = snapshot == null ? null : snapshot.get("features");
            if (!(f instanceof Map<?, ?> fm)) continue;
            Map<String, Object> features = new LinkedHashMap<>();
            for (Map.Entry<?, ?> e : fm.entrySet()) {
                if (e.getKey() instanceof String k && FEATURES.contains(k) && e.getValue() instanceof Number n && Double.isFinite(n.doubleValue())) features.put(k, n.doubleValue());
            }
            if (features.size() < MIN_KNOWN_FEATURES) continue;
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("features", features);
            row.put("label", a.getStatus() == AllocationStatus.DECLINED ? 0 : 1);
            rows.add(row);
        }
        return rows;
    }

    /** Fits a model now. @return the validation report; the model is stored (and used) only when the gates adopted it. */
    public Map<String, Object> train(AuthUser actor) {
        if (!training.compareAndSet(false, true)) throw ApiException.conflict("A training run is already in progress");
        try {
            List<Map<String, Object>> rows = collectRows();
            JsonNode answer = ranker.train(Map.of("rows", rows));
            if (answer == null) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "The recommender service could not be reached, so nothing was trained.");
            Map<String, Object> report = mapper.convertValue(answer.get("report"), new TypeReference<LinkedHashMap<String, Object>>() {});
            JsonNode model = answer.get("model");
            boolean stored = false;
            if (model != null && !model.isNull()) {
                Map<String, Object> payload = mapper.convertValue(model, new TypeReference<LinkedHashMap<String, Object>>() {});
                boolean selected = model.path("meta").path("selected").asBoolean(false);
                RankerModelRow row = new RankerModelRow();
                row.setSource(model.path("meta").path("source").asText("outcomes"));
                row.setSelected(selected);
                row.setOutcomes(model.path("meta").path("n_outcomes").asInt(rows.size()));
                row.setPayload(payload);
                tx.executeWithoutResult(s -> {
                    models.deactivateAll();
                    models.save(row);
                });
                stored = true;
            }
            audit.action("ranker.trained").actor(actor).detail("outcomes", rows.size()).detail("stored", stored).detail("adopted", Boolean.TRUE.equals(report.get("selected"))).write();
            report.put("stored", stored);
            return report;
        } finally {
            training.set(false);
        }
    }

    /** Whether enough NEW decisions have arrived since the last model to be worth a retrain. */
    static boolean shouldRetrain(long decided, int usedByLatest) {
        return decided >= MIN_OUTCOMES && decided - usedByLatest >= RETRAIN_EVERY;
    }

    /** Called after an employee answers a request. Runs in the background; a failed retrain never affects anyone's request. */
    public void maybeRetrainAsync() {
        try {
            long decided = allocations.countByStatusIn(DECIDED);
            RankerModelRow latest = models.findFirstByActiveTrueOrderByIdDesc().orElse(null);
            int used = latest == null ? 0 : latest.getOutcomes();
            if (!shouldRetrain(decided, used) || training.get()) return;
            background.execute(() -> {
                try {
                    train(null);
                } catch (Exception e) {
                    log.warn("automatic ranker retraining did not complete: {}", e.getMessage());
                }
            });
        } catch (RuntimeException e) {
            log.warn("could not decide whether to retrain the ranker", e);
        }
    }
}
