package com.intelligentallocator.matching;

import com.intelligentallocator.util.TextNorm;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Used only when the Flask recommender cannot be reached: a transparent two-term formula so the product keeps working, with the response
 * saying so (kind "fallback"). Score = 0.2 x skill coverage + 0.8 x text similarity (TF-IDF cosine, relative to the best candidate).
 * It is deliberately simpler than the recommender's 15-feature score; the employer is told which one ranked the list.
 */
public final class FallbackRanker {
    private FallbackRanker() {}

    public static final double W_SKILL = 0.2;
    public static final double W_TEXT = 0.8;

    /** Cosine similarity of sublinear TF-IDF vectors (unigrams), problem versus each candidate; 0 when there is no text. */
    public static List<Double> textScores(String problemText, List<String> candidateTexts) {
        List<List<String>> docs = new ArrayList<>();
        docs.add(tokens(problemText));
        for (String t : candidateTexts) docs.add(tokens(t));
        Map<String, Integer> df = new HashMap<>();
        for (List<String> d : docs) for (String term : new java.util.HashSet<>(d)) df.merge(term, 1, Integer::sum);
        int n = docs.size();
        List<Map<String, Double>> vectors = new ArrayList<>();
        for (List<String> d : docs) {
            Map<String, Integer> tf = new HashMap<>();
            for (String term : d) tf.merge(term, 1, Integer::sum);
            Map<String, Double> v = new HashMap<>();
            double norm = 0;
            for (Map.Entry<String, Integer> e : tf.entrySet()) {
                double w = (1.0 + Math.log(e.getValue())) * (Math.log((1.0 + n) / (1.0 + df.get(e.getKey()))) + 1.0);
                v.put(e.getKey(), w);
                norm += w * w;
            }
            norm = Math.sqrt(norm);
            if (norm > 0) { final double fn = norm; v.replaceAll((k, w) -> w / fn); }
            vectors.add(v);
        }
        List<Double> out = new ArrayList<>();
        Map<String, Double> p = vectors.get(0);
        for (int i = 1; i < vectors.size(); i++) {
            double dot = 0;
            for (Map.Entry<String, Double> e : vectors.get(i).entrySet()) dot += e.getValue() * p.getOrDefault(e.getKey(), 0.0);
            out.add(dot);
        }
        return out;
    }

    private static List<String> tokens(String text) {
        List<String> out = new ArrayList<>();
        for (String t : TextNorm.tokens(text == null ? "" : text)) if (t.length() > 1 && !TextNorm.STOPWORDS.contains(t)) out.add(TextNorm.stem(t));
        return out;
    }
}
