package com.intelligentallocator.service;

import com.intelligentallocator.domain.DocumentKind;
import com.intelligentallocator.util.TextNorm;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Decides whether an uploaded document is one of the three kinds the platform accepts (resume / CV, certificate, research paper) and which.
 *
 * <p>Deliberately rules, not a model: there is no verified labelled set of certificates or papers to train on, and a refusal has to be explainable to
 * the person who was refused. Every decision carries the evidence it was based on, e.g. "3 of 6 CV sections: experience, education, skills". The rules
 * are checked against the real CVs of the TalentCLEF corpus (recall) and against non-CV text (see DocumentClassifierTest and docs/EVALUATION.md).
 */
public final class DocumentClassifier {
    private DocumentClassifier() {}

    /** @param kind null when the document is none of the accepted kinds; @param evidence why, in words the person can read */
    public record Result(DocumentKind kind, String evidence) {
        public boolean accepted() { return kind != null; }
    }

    private static final int CERTIFICATE_MAX_CHARS = 6000;
    private static final int MIN_CV_GROUPS = 3;
    private static final int MIN_PAPER_SIGNALS = 4;
    private static final int MIN_CERTIFICATE_PHRASES = 2;

    /** Section-heading groups of a CV: a short line that starts with one of the words. */
    private static final String[][] CV_GROUPS = {
        {"summary", "Summary", "summary|objective|profile|about me|career objective|professional profile|personal statement"},
        {"experience", "Experience", "experience|work experience|professional experience|employment|work history|employment history|internships?|career history"},
        {"education", "Education", "education|academic background|academic qualifications?|qualifications|educational background"},
        {"skills", "Skills", "skills|technical skills|core competenc\\w+|key skills|skills summary|areas of expertise|competenc\\w+|technologies|tech stack"},
        {"projects", "Projects", "projects?|academic projects?|personal projects?|project experience|key projects?|selected projects?"},
        {"certifications", "Certifications", "certifications?|certificates|licen[cs]es|achievements|awards|honou?rs|accomplishments|publications|languages|volunteer\\w*|interests|training"},
    };
    private static final Pattern[] CV_GROUP_PATTERNS = new Pattern[CV_GROUPS.length];
    static {
        for (int i = 0; i < CV_GROUPS.length; i++) CV_GROUP_PATTERNS[i] = Pattern.compile("(?im)^\\s*(?:" + CV_GROUPS[i][2] + ")\\b[^\\n]{0,40}$");
    }
    private static final Pattern EMAIL = Pattern.compile("[\\w.+-]+@[\\w-]+(?:\\.[\\w-]+)+");
    private static final Pattern PHONE = Pattern.compile("(?:\\+?\\d[\\d ()-]{8,}\\d)");
    private static final Pattern PROFILE_LINK = Pattern.compile("(?i)linkedin\\.com|github\\.com");
    private static final Pattern DATE_RANGE = Pattern.compile("(?i)(?:\\b(?:19|20)\\d\\d\\b\\s*(?:-|\\u2013|\\u2014|to)\\s*(?:\\b(?:19|20)\\d\\d\\b|present|current|now))");

    private static final String[] CERTIFICATE_PHRASES = {
        "this is to certify", "this certifies", "certificate of", "has successfully completed", "successfully completed", "is hereby awarded",
        "awarded to", "presented to", "credential id", "certificate id", "certificate number", "issued by", "issued on", "date of issue",
        "valid until", "valid through", "expiry date", "expires on", "in recognition of", "has passed the", "has been awarded", "verify this certificate",
        "certification number", "candidate id", "completion certificate", "certificate of completion", "certificate of achievement", "certificate of participation"};

    private static final Pattern[] PAPER_SIGNALS = {
        Pattern.compile("(?im)^\\s*(?:\\d+\\.?\\s*)?abstract\\b"),
        Pattern.compile("(?im)^\\s*(?:(?:\\d+|[ivx]+)\\.?\\s*)?introduction\\b"),
        Pattern.compile("(?im)^\\s*(?:(?:\\d+|[ivx]+)\\.?\\s*)?(?:related work|literature review|background|prior work)\\b"),
        Pattern.compile("(?im)^\\s*(?:(?:\\d+|[ivx]+)\\.?\\s*)?(?:method|methods|methodology|proposed (?:method|approach|system)|approach|materials and methods)\\b"),
        Pattern.compile("(?im)^\\s*(?:(?:\\d+|[ivx]+)\\.?\\s*)?(?:experiments?|experimental (?:setup|results)|results|evaluation|results and discussion|discussion)\\b"),
        Pattern.compile("(?im)^\\s*(?:(?:\\d+|[ivx]+)\\.?\\s*)?(?:conclusions?|conclusion and future work|future work)\\b"),
        Pattern.compile("(?im)^\\s*(?:references|bibliography)\\b"),
        Pattern.compile("(?i)\\b(?:keywords|index terms)\\s*[:\\u2014-]"),
        Pattern.compile("(?i)\\b(?:doi:|doi\\.org|arxiv|proceedings of|international conference|journal of|ieee|acm|springer|elsevier)\\b"),
        Pattern.compile("(?i)\\bet al\\.?[ ,]|\\[\\d{1,3}(?:[,\\u2013-]\\s*\\d{1,3})*\\]"),
    };
    private static final String[] PAPER_NAMES = {"abstract", "introduction", "related work", "method", "results", "conclusion", "references", "keywords", "venue or DOI", "citations"};
    private static final int PAPER_ABSTRACT = 0, PAPER_REFERENCES = 6;

    public static Result classify(String text) {
        if (text == null || text.isBlank()) return new Result(null, "The document has no readable text.");
        String body = TextNorm.clean(text);
        String lower = body.toLowerCase(java.util.Locale.ROOT);

        List<String> certHits = new ArrayList<>();
        for (String phrase : CERTIFICATE_PHRASES) if (lower.contains(phrase) && !certHits.contains(phrase)) certHits.add(phrase);
        boolean certificateLike = body.length() <= CERTIFICATE_MAX_CHARS && certHits.size() >= MIN_CERTIFICATE_PHRASES;

        List<String> paperHits = new ArrayList<>();
        boolean[] paperFlags = new boolean[PAPER_SIGNALS.length];
        for (int i = 0; i < PAPER_SIGNALS.length; i++) if (PAPER_SIGNALS[i].matcher(body).find()) { paperFlags[i] = true; paperHits.add(PAPER_NAMES[i]); }
        boolean paperLike = paperHits.size() >= MIN_PAPER_SIGNALS && (paperFlags[PAPER_ABSTRACT] || paperFlags[PAPER_REFERENCES]);

        Set<String> cvGroups = new LinkedHashSet<>();
        for (int i = 0; i < CV_GROUPS.length; i++) if (CV_GROUP_PATTERNS[i].matcher(body).find()) cvGroups.add(CV_GROUPS[i][1].toLowerCase(java.util.Locale.ROOT));
        boolean contact = EMAIL.matcher(body).find() || PHONE.matcher(body).find() || PROFILE_LINK.matcher(body).find();
        boolean dated = DATE_RANGE.matcher(body).find();
        boolean cvLike = cvGroups.size() >= MIN_CV_GROUPS || (cvGroups.size() >= 2 && contact && dated);

        // A research paper also has "introduction / results" headings but never a CV's experience/education/skills; a CV never has abstract + references.
        if (paperLike && !(cvGroups.size() >= MIN_CV_GROUPS)) return new Result(DocumentKind.RESEARCH_PAPER, "Research paper: found " + String.join(", ", paperHits) + ".");
        if (certificateLike && !cvLike) return new Result(DocumentKind.CERTIFICATE, "Certificate: found the wording \"" + String.join("\", \"", certHits.subList(0, Math.min(3, certHits.size()))) + "\".");
        if (cvLike) return new Result(DocumentKind.RESUME, "Resume / CV: found the sections " + String.join(", ", cvGroups) + (contact ? " and contact details" : "") + ".");
        if (certificateLike) return new Result(DocumentKind.CERTIFICATE, "Certificate: found the wording \"" + String.join("\", \"", certHits.subList(0, Math.min(3, certHits.size()))) + "\".");
        return new Result(null, "It does not look like a resume, a certificate or a research paper (found " + cvGroups.size() + " of the usual CV sections, "
            + certHits.size() + " certificate phrases and " + paperHits.size() + " research-paper sections).");
    }
}
