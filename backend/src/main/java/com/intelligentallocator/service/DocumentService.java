package com.intelligentallocator.service;

import com.intelligentallocator.catalog.SkillIndex;
import com.intelligentallocator.catalog.SkillIndexHolder;
import com.intelligentallocator.config.AppProperties;
import com.intelligentallocator.domain.Document;
import com.intelligentallocator.domain.DocumentKind;
import com.intelligentallocator.domain.DocumentSkillMention;
import com.intelligentallocator.domain.EmployeeSkill;
import com.intelligentallocator.domain.Skill;
import com.intelligentallocator.dto.AuthDtos.MessageOut;
import com.intelligentallocator.dto.EmployeeDtos.DocumentOut;
import com.intelligentallocator.dto.EmployeeDtos.SuggestionOut;
import com.intelligentallocator.dto.PartialBody;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.repository.DocumentRepository;
import com.intelligentallocator.repository.DocumentSkillMentionRepository;
import com.intelligentallocator.repository.EmployeeSkillRepository;
import com.intelligentallocator.security.AuthUser;
import com.intelligentallocator.security.Vault;
import com.intelligentallocator.util.Hashes;
import com.intelligentallocator.util.LevelParser;
import com.intelligentallocator.util.TextNorm;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * An employee's documents (resume, certificates, proofs). Files are encrypted at rest ({@link Vault}); readable types are searched for
 * catalogue skills, which become suggestions and - at the neutral default level - entries on the profile that the employee then refines.
 */
@Service
public class DocumentService {
    private static final Logger log = LoggerFactory.getLogger(DocumentService.class);
    static final int MAX_DOCUMENTS = 60;
    static final int MAX_MENTIONS_PER_DOCUMENT = 80;
    static final Set<String> SAFE_DOWNLOAD_TYPES = Set.of("application/pdf", "text/plain", "text/csv", "image/png", "image/jpeg", "image/gif", "image/webp",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
    private static final Pattern UNSAFE_NAME = Pattern.compile("[\\x00-\\x1f\\x7f<>:\"|?*]");

    public record FileDownload(byte[] content, String mediaType, String filename) {}

    private final DocumentRepository documents;
    private final DocumentSkillMentionRepository mentions;
    private final EmployeeSkillRepository skills;
    private final SkillIndexHolder indexHolder;
    private final TextExtractor extractor;
    private final Vault vault;
    private final AppProperties props;
    private final AuditService audit;
    private final TransactionTemplate tx;

    public DocumentService(DocumentRepository documents, DocumentSkillMentionRepository mentions, EmployeeSkillRepository skills, SkillIndexHolder indexHolder,
                           TextExtractor extractor, Vault vault, AppProperties props, AuditService audit, TransactionTemplate tx) {
        this.documents = documents;
        this.mentions = mentions;
        this.skills = skills;
        this.indexHolder = indexHolder;
        this.extractor = extractor;
        this.vault = vault;
        this.props = props;
        this.audit = audit;
        this.tx = tx;
    }

    // ----------------------------------------------------------------------------------------------- mapping
    public static DocumentOut documentOut(Document d) { return documentOut(d, List.of(), null); }

    public static DocumentOut documentOut(Document d, List<SuggestionOut> suggestions, String detail) {
        return new DocumentOut(d.getId(), d.getKind(), d.getTitle(), d.getOriginalFilename(), d.getContentType(), d.getSizeBytes(), d.getUploadedAt(), d.getExtractionStatus(),
            detail, d.isSharedWithEmployers(), d.getEmployeeSkillId(), suggestions, new ArrayList<>());
    }

    /** Skills found in the employee's documents (optionally only some documents), most-mentioned first, one row per catalogue skill. */
    List<SuggestionOut> suggestions(long employeeId, Set<Long> documentIds) {
        Set<Long> have = skills.catalogueSkillIdsOf(employeeId);
        List<SuggestionOut> out = new ArrayList<>();
        Set<Long> seen = new HashSet<>();
        for (Object[] row : mentions.suggestionsFor(employeeId)) {
            DocumentSkillMention m = (DocumentSkillMention) row[0];
            Skill s = (Skill) row[1];
            Document d = (Document) row[2];
            if (documentIds != null && !documentIds.contains(d.getId())) continue;
            if (documentIds == null && !seen.add(s.getId())) continue;
            out.add(new SuggestionOut(s.getId(), s.getLabel(), s.getKind().value(), m.getMention(), m.getOccurrences(), d.getId(), d.getTitle(), have.contains(s.getId())));
        }
        return out;
    }

    static String safeFilename(String name) {
        String n = TextNorm.clean(name == null ? "file" : name).replace('\\', '/');
        n = n.substring(n.lastIndexOf('/') + 1);
        n = UNSAFE_NAME.matcher(n).replaceAll("_");
        n = n.replaceAll("^[ .]+|[ .]+$", "");
        if (n.isEmpty()) n = "file";
        return n.length() > 200 ? n.substring(0, 200) : n;
    }

    /** Account erasure: removes every stored file of one employee. Best effort; a leftover file is logged, never fatal. */
    public void eraseFolderOf(long employeeId) {
        Path dir = folderOf(employeeId);
        if (!Files.isDirectory(dir)) return;
        try (var walk = Files.walk(dir)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> {
                try { Files.deleteIfExists(p); } catch (IOException e) { log.warn("could not remove {}", p, e); }
            });
        } catch (IOException e) {
            log.warn("could not list {} for erasure", dir, e);
        }
    }

    private Path folderOf(long employeeId) { return Path.of(props.upload().dir()).resolve(String.valueOf(employeeId)); }

    // ----------------------------------------------------------------------------------------------- queries
    /** Every document with the skills found in it (the same skill may appear under several documents). */
    public List<DocumentOut> list(AuthUser me) {
        return tx.execute(s -> {
            Map<Long, List<SuggestionOut>> byDocument = skillsByDocument(me.id());
            return documents.findByEmployeeIdOrderByUploadedAtDesc(me.id()).stream()
                .map(d -> documentOut(d, byDocument.getOrDefault(d.getId(), List.of()), null)).toList();
        });
    }

    Map<Long, List<SuggestionOut>> skillsByDocument(long employeeId) {
        Set<Long> have = skills.catalogueSkillIdsOf(employeeId);
        Map<Long, List<SuggestionOut>> out = new HashMap<>();
        for (Object[] row : mentions.suggestionsFor(employeeId)) {
            DocumentSkillMention m = (DocumentSkillMention) row[0];
            Skill sk = (Skill) row[1];
            Document d = (Document) row[2];
            out.computeIfAbsent(d.getId(), k -> new ArrayList<>())
                .add(new SuggestionOut(sk.getId(), sk.getLabel(), sk.getKind().value(), m.getMention(), m.getOccurrences(), d.getId(), d.getTitle(), have.contains(sk.getId())));
        }
        return out;
    }

    private Document own(AuthUser me, long id) {
        return documents.findById(id).filter(d -> d.getEmployeeId().equals(me.id())).orElseThrow(() -> ApiException.notFound("Document not found"));
    }

    public DocumentOut get(AuthUser me, long id) {
        return tx.execute(s -> { Document d = own(me, id); return documentOut(d, suggestions(me.id(), Set.of(d.getId())), null); });
    }

    public List<SuggestionOut> suggestionsFor(AuthUser me) {
        return tx.execute(s -> suggestions(me.id(), null).stream().filter(x -> !x.alreadyAdded()).limit(60).toList());
    }

    // ----------------------------------------------------------------------------------------------- upload
    /**
     * Not transactional as a whole on purpose: the file is written first and removed again if the database work fails, so a file never stays
     * on disk without a row that points to it.
     */
    public DocumentOut upload(AuthUser me, byte[] data, String originalName, String contentType, DocumentKind kind, String title, boolean shared, Long employeeSkillId) {
        SkillIndex index = indexHolder.get();
        if (data == null || data.length == 0) throw ApiException.unprocessable("The file is empty");
        if (data.length > props.upload().maxBytes()) throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "File is larger than " + props.upload().maxMb() + " MB");
        Long count = tx.execute(s -> documents.countByEmployeeId(me.id()));
        if (count != null && count >= MAX_DOCUMENTS) throw ApiException.conflict("You can keep at most " + MAX_DOCUMENTS + " documents. Delete one first.");
        if (employeeSkillId != null) tx.executeWithoutResult(s -> ownSkill(me, employeeSkillId));

        String filename = safeFilename(originalName);

        // 1. Read the file, decide what kind of document it is and look for skills BEFORE anything is stored. Only a resume / CV, a certificate or a
        //    research paper is accepted, and only when it really shows skills; anything else is refused with the reason: no row, no file on disk,
        //    no half-finished upload. A failure inside this step is a real fault and is allowed to surface as such.
        TextExtractor.Extraction extraction = extractor.extract(filename, data);
        String text = extraction.text();
        if (text == null || text.isBlank()) {
            log.info("upload refused for user {}: no readable text (status={})", me.id(), extraction.status());
            throw ApiException.unprocessable("Invalid document: no text could be read from this file"
                + (extraction.detail() == null || extraction.detail().isBlank() ? "." : " (" + extraction.detail() + ").")
                + " Upload a resume, a certificate or a research paper as a text-based PDF, a Word file or a clear scan.");
        }
        DocumentClassifier.Result docType = DocumentClassifier.classify(text);
        if (!docType.accepted()) {
            log.info("upload refused for user {}: not a resume, certificate or paper ({})", me.id(), docType.evidence());
            throw ApiException.unprocessable("Invalid document: " + docType.evidence() + " Only a resume / CV, a certificate or a research paper can be uploaded.");
        }
        var found = new ArrayList<>(index.extractFromDocument(text));
        found.sort(Comparator.comparingInt((SkillIndex.Mention m) -> -m.count()));
        List<SkillIndex.Mention> top = new ArrayList<>(found.subList(0, Math.min(MAX_MENTIONS_PER_DOCUMENT, found.size())));
        int needed = minimumSkills(docType.kind());
        if (top.size() < needed) {
            String names = top.isEmpty() ? "" : " Found only: " + String.join(", ", top.stream().map(m -> index.skills.get(m.skillId()).label()).toList()) + ".";
            log.info("upload refused for user {}: {} skills in a {}", me.id(), top.size(), docType.kind());
            throw ApiException.unprocessable(top.isEmpty()
                ? "Cannot find any skills in this document. It reads as a " + describe(docType.kind()) + ", but it does not mention any skill we recognise. Upload a resume, a certificate or a research paper that describes what you can do."
                : "Cannot find enough skills in this document: a " + describe(docType.kind()) + " should name at least " + needed + " and only " + top.size() + " were found." + names);
        }
        final DocumentKind detectedKind = docType.kind();

        // 2. Store the encrypted file, then the row, its skill mentions and the new profile skills in ONE transaction.
        String ext = filename.contains(".") ? filename.substring(filename.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "") : "";
        ext = ext.length() > 8 ? ext.substring(0, 8) : ext;
        String storageName = UUID.randomUUID().toString().replace("-", "") + (ext.isEmpty() ? "" : "." + ext);
        Path stored = folderOf(me.id()).resolve(storageName);
        try {
            Files.createDirectories(stored.getParent());
            Files.write(stored, vault.encryptFile(data, me.id(), storageName));     // encrypted at rest; the plaintext stays in memory only
            try { Files.setPosixFilePermissions(stored, PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException | IOException ignored) { /* Windows */ }
        } catch (IOException e) {
            throw new IllegalStateException("Could not store the file", e);
        }
        try {
            String type = contentType == null || contentType.isBlank() ? guessType(filename) : contentType;
            final List<SkillIndex.Mention> mentionsToSave = top;
            List<String> added = new ArrayList<>();
            Document saved = tx.execute(s -> {
                Document d = new Document();
                d.setEmployeeId(me.id());
                d.setEmployeeSkillId(employeeSkillId);
                d.setKind(detectedKind);
                String t = TextNorm.clean(title == null ? "" : title).trim();
                d.setTitle(cut(t.isEmpty() ? filename : t, 200));
                d.setOriginalFilename(filename);
                d.setContentType(cut(type, 120));
                d.setSizeBytes(data.length);
                d.setSha256(Hashes.sha256(data));
                d.setStorageName(storageName);
                d.setExtractedText(extraction.text());
                d.setExtractionStatus(extraction.status());
                d.setSharedWithEmployers(shared);
                Document row = documents.saveAndFlush(d);
                for (SkillIndex.Mention m : mentionsToSave) {
                    DocumentSkillMention mention = new DocumentSkillMention();
                    mention.setDocumentId(row.getId());
                    mention.setSkillId(m.skillId());
                    mention.setMention(cut(m.text(), 255));
                    mention.setOccurrences(m.count());
                    mentions.save(mention);
                }
                mentions.flush();
                added.addAll(autoAddSkills(me.id(), mentionsToSave.stream().map(SkillIndex.Mention::skillId).toList(), index));
                return row;
            });
            audit.action("document.uploaded").actor(me).target("document", saved.getId()).detail("size_bytes", saved.getSizeBytes()).detail("shared", saved.isSharedWithEmployers())
                .detail("skills_found", mentionsToSave.size()).write();
            List<SuggestionOut> suggestions;
            try {
                suggestions = tx.execute(s -> suggestions(me.id(), Set.of(saved.getId())));
            } catch (RuntimeException e) {
                log.error("document {} was saved but its suggestions could not be listed", saved.getId(), e);
                suggestions = List.of();
            }
            DocumentOut base = documentOut(saved, suggestions, extraction.detail());
            return new DocumentOut(base.id(), base.kind(), base.title(), base.originalFilename(), base.contentType(), base.sizeBytes(), base.uploadedAt(), base.extractionStatus(),
                base.extractionDetail(), base.sharedWithEmployers(), base.employeeSkillId(), base.suggestions(), added);
        } catch (RuntimeException e) {
            try { Files.deleteIfExists(stored); } catch (IOException io) { log.warn("could not remove {}", stored, io); }     // never leave a file no row points to
            throw e;
        }
    }

    /** A resume lists several skills, a paper at least a couple of techniques, a certificate usually one: fewer means the document is not about skills. */
    static int minimumSkills(DocumentKind kind) {
        return switch (kind) { case RESUME -> 3; case RESEARCH_PAPER -> 2; default -> 1; };
    }

    static String describe(DocumentKind kind) {
        return switch (kind) { case RESUME -> "resume / CV"; case RESEARCH_PAPER -> "research paper"; case CERTIFICATE -> "certificate"; default -> "document"; };
    }

    private EmployeeSkill ownSkill(AuthUser me, long id) {
        return skills.findById(id).filter(s -> s.getEmployeeId().equals(me.id())).orElseThrow(() -> ApiException.notFound("Skill not found"));
    }

    /** Puts skills found in a document on the profile at the default level; the employee refines the level later. */
    private List<String> autoAddSkills(long employeeId, List<Long> skillIds, SkillIndex index) {
        Set<String> have = new HashSet<>(skills.labelKeysOf(employeeId));
        List<String> added = new ArrayList<>();
        for (Long id : new LinkedHashSet<>(skillIds)) {
            SkillIndex.SkillInfo info = index.skills.get(id);
            if (info == null) continue;
            String key = TextNorm.compactKey(info.label());
            key = key.length() > 255 ? key.substring(0, 255) : key;
            if (key.isEmpty() || !have.add(key)) continue;
            EmployeeSkill s = new EmployeeSkill();
            s.setEmployeeId(employeeId);
            s.setSkillId(id);
            s.setLabel(cut(info.label(), 255));
            s.setLabelKey(key);
            s.setLevel(LevelParser.DEFAULT_LEVEL);
            s.setLevelAssumed(true);
            s.setFromDocument(true);
            skills.save(s);
            added.add(info.label());
        }
        skills.flush();
        return added;
    }

    // ----------------------------------------------------------------------------------------------- change / delete
    public DocumentOut update(AuthUser me, long id, PartialBody body) {
        String title = body.text("title", 1, 200);
        String kindText = body.text("kind", 1, 20);
        Boolean shared = body.bool("shared_with_employers");
        Number skillLink = body.has("employee_skill_id") && !body.isNull("employee_skill_id") ? (Number) numberOf(body, "employee_skill_id") : null;
        boolean clear = Boolean.TRUE.equals(body.bool("clear_skill_link"));
        DocumentKind kind = null;
        if (kindText != null) {
            try { kind = DocumentKind.valueOf(kindText); } catch (IllegalArgumentException e) { throw ApiException.unprocessable("kind: must be RESUME, CERTIFICATE or RESEARCH_PAPER"); }
        }
        DocumentKind finalKind = kind;
        return tx.execute(s -> {
            Document d = own(me, id);
            if (title != null) d.setTitle(title);
            if (finalKind != null) d.setKind(finalKind);
            if (shared != null) d.setSharedWithEmployers(shared);
            if (clear) d.setEmployeeSkillId(null);
            else if (skillLink != null) { ownSkill(me, skillLink.longValue()); d.setEmployeeSkillId(skillLink.longValue()); }
            documents.saveAndFlush(d);
            return documentOut(d);
        });
    }

    private static Number numberOf(PartialBody body, String field) {
        var v = body.raw(field);
        if (!v.isIntegralNumber()) throw ApiException.unprocessable(field + ": must be a whole number");
        return v.asLong();
    }

    public MessageOut delete(AuthUser me, long id) {
        String[] storage = new String[1];
        tx.executeWithoutResult(s -> {
            Document d = own(me, id);
            storage[0] = d.getStorageName();
            documents.delete(d);
            documents.flush();
            skills.deleteOrphanedAutoSkills(me.id());       // auto-added skills no remaining document mentions go away; confirmed ones stay
        });
        try { Files.deleteIfExists(folderOf(me.id()).resolve(storage[0])); } catch (IOException e) { log.warn("could not remove file of document {}", id, e); }
        audit.action("document.deleted").actor(me).target("document", id).write();
        return new MessageOut("Document deleted");
    }

    // ----------------------------------------------------------------------------------------------- download
    public FileDownload download(AuthUser me, long id) {
        Document d = tx.execute(s -> own(me, id));
        return fileOf(d);
    }

    /** Shared by the owner and by employers (the controller decides who may call it). */
    public FileDownload fileOf(Document d) {
        Path path = folderOf(d.getEmployeeId()).resolve(d.getStorageName());
        if (!Files.isRegularFile(path)) throw new ApiException(HttpStatus.GONE, "The stored file is missing");
        byte[] content;
        try {
            content = vault.decryptFile(Files.readAllBytes(path), d.getEmployeeId(), d.getStorageName());
        } catch (Vault.VaultException e) {
            log.error("document {} could not be decrypted: {}", d.getId(), e.getMessage());
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "The stored file could not be decrypted. The error has been logged.");
        } catch (IOException e) {
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "The stored file could not be read.");
        }
        String media = SAFE_DOWNLOAD_TYPES.contains(d.getContentType()) ? d.getContentType() : "application/octet-stream";
        return new FileDownload(content, media, d.getOriginalFilename());
    }

    private static String guessType(String filename) {
        String t = java.net.URLConnection.guessContentTypeFromName(filename);
        return t == null ? "application/octet-stream" : t;
    }

    private static String cut(String s, int max) { return s.length() <= max ? s : s.substring(0, max); }
}
