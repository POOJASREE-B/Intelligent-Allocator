package com.intelligentallocator.service;

import com.intelligentallocator.config.AppProperties;
import com.intelligentallocator.security.Vault;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Brings everything stored in the database and in the uploads folder under the CURRENT primary key, bound to its own column:
 * (a) once after encryption was switched on, to protect data written earlier, and (b) after a new key was put FIRST in DATA_ENCRYPTION_KEY
 * (the old keys stay listed behind it), to rotate. Safe to repeat: items that are already current are skipped, so a normal start does nothing.
 * Files are replaced atomically (written beside, then renamed), so a crash never leaves half a file. A row that cannot be opened (a key that
 * is no longer configured) is counted and logged, never overwritten or guessed at.
 */
@Component
@Order(2)
public class EncryptionMigration implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(EncryptionMigration.class);

    public record Report(int texts, int secrets, int files, int failed) {
        public boolean anything() { return texts + secrets + files + failed > 0; }
    }

    private final JdbcTemplate jdbc;
    private final Vault vault;
    private final MfaService mfa;
    private final AppProperties props;

    public EncryptionMigration(JdbcTemplate jdbc, Vault vault, MfaService mfa, AppProperties props) {
        this.jdbc = jdbc;
        this.vault = vault;
        this.mfa = mfa;
        this.props = props;
    }

    @Override
    public void run(ApplicationArguments args) {
        try {
            Report report = run();
            if (report.anything()) {
                if (report.failed() > 0) log.error("Encryption at rest: {} - {} item(s) could not be opened with the configured keys (is an old key missing from DATA_ENCRYPTION_KEY?)", report, report.failed());
                else log.info("Encryption at rest: {}", report);
            }
        } catch (RuntimeException e) {
            log.error("Encryption migration did not complete; the application keeps running and it will be tried again at the next start", e);
        }
    }

    public Report run() {
        int texts = 0, secrets = 0, files = 0, failed = 0;
        int[] t = resealColumn("documents", "id", "extracted_text", Vault.CTX_DOCUMENT_TEXT);
        texts += t[0]; failed += t[1];
        t = resealColumn("employee_profiles", "user_id", "bio", Vault.CTX_PROFILE_BIO);
        texts += t[0]; failed += t[1];
        for (Map<String, Object> row : jdbc.queryForList("SELECT id, totp_secret_enc FROM users WHERE totp_secret_enc IS NOT NULL")) {
            try {
                String fresh = mfa.resealed((String) row.get("totp_secret_enc"));
                if (fresh != null) {
                    jdbc.update("UPDATE users SET totp_secret_enc = ? WHERE id = ?", fresh, row.get("id"));
                    secrets++;
                }
            } catch (RuntimeException e) {
                failed++;
                log.warn("two-factor secret of user {} could not be re-sealed: {}", row.get("id"), e.getMessage());
            }
        }
        Path base = Path.of(props.upload().dir());
        for (Map<String, Object> row : jdbc.queryForList("SELECT employee_id, storage_name FROM documents")) {
            long owner = ((Number) row.get("employee_id")).longValue();
            String name = (String) row.get("storage_name");
            Path path = base.resolve(String.valueOf(owner)).resolve(name).normalize();
            if (!path.startsWith(base.normalize()) || !Files.isRegularFile(path)) continue;
            try {
                byte[] blob = Files.readAllBytes(path);
                if (!vault.fileNeedsNewKey(blob)) continue;
                byte[] fresh = vault.encryptFile(vault.decryptFile(blob, owner, name), owner, name);
                Path temp = path.resolveSibling(path.getFileName() + ".tmp");
                Files.write(temp, fresh);
                try { Files.setPosixFilePermissions(temp, PosixFilePermissions.fromString("rw-------")); } catch (UnsupportedOperationException | IOException ignored) { /* Windows */ }
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                files++;
            } catch (IOException | RuntimeException e) {
                failed++;
                log.warn("stored file {} could not be re-sealed: {}", path.getFileName(), e.getMessage());
            }
        }
        return new Report(texts, secrets, files, failed);
    }

    /** @return {rewritten, failed} */
    private int[] resealColumn(String table, String keyColumn, String column, String context) {
        int done = 0, failed = 0;
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT " + keyColumn + " AS k, " + column + " AS v FROM " + table + " WHERE " + column + " IS NOT NULL");
        for (Map<String, Object> row : rows) {
            try {
                String fresh = vault.resealText((String) row.get("v"), context);
                if (fresh == null) continue;
                jdbc.update("UPDATE " + table + " SET " + column + " = ? WHERE " + keyColumn + " = ?", fresh, row.get("k"));
                done++;
            } catch (RuntimeException e) {
                failed++;
                log.warn("{}.{} row {} could not be re-sealed: {}", table, column, row.get("k"), e.getMessage());
            }
        }
        return new int[] {done, failed};
    }
}
