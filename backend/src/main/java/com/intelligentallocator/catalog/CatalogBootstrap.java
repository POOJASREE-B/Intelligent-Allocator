package com.intelligentallocator.catalog;

import com.intelligentallocator.config.AppProperties;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * On first start (empty catalogue) imports the ESCO and O*NET archives in the background, so the web server is up at once;
 * until the import finishes, skill search answers 503 and the health endpoint reports {@code catalog: "importing"}.
 */
@Component
@Order(10)
public class CatalogBootstrap implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(CatalogBootstrap.class);
    private final AppProperties props;
    private final CatalogImporter importer;
    private final SkillIndexHolder holder;
    private final AtomicReference<String> state = new AtomicReference<>("idle");

    public CatalogBootstrap(AppProperties props, CatalogImporter importer, SkillIndexHolder holder) {
        this.props = props;
        this.importer = importer;
        this.holder = holder;
    }

    /** idle | importing | ready | failed | missing */
    public String state() { return state.get(); }

    @Override
    public void run(ApplicationArguments args) {
        if (!importer.isEmpty()) {
            // a catalogue from before the computing scope (or under an older scope version) is brought up to date in place, then indexed
            state.set("importing");
            Thread warm = new Thread(() -> {
                try {
                    if (importer.syncScope(Path.of(props.catalog().rawDir()), msg -> log.info("[catalogue] {}", msg))) holder.invalidate();
                    state.set("ready");
                    holder.getOrNull();
                } catch (Exception e) {
                    log.warn("could not bring the catalogue up to the current scope: {}", e.toString(), e);
                    state.set("ready");
                    try { holder.getOrNull(); } catch (RuntimeException ignored) { /* reported above */ }
                }
            }, "skill-index-warmup");
            warm.setDaemon(true);
            warm.start();
            return;
        }
        if (!props.catalog().importOnStartup()) { state.set("missing"); log.warn("The skills catalogue is empty and import-on-startup is off."); return; }
        state.set("importing");
        Thread t = new Thread(() -> {
            try {
                importer.importCatalog(Path.of(props.catalog().rawDir()), false, msg -> log.info("[catalogue] {}", msg));
                holder.invalidate();
                holder.get();
                state.set("ready");
            } catch (Exception e) {
                state.set("failed");
                log.error("Catalogue import failed: {}", e.getMessage(), e);
            }
        }, "catalog-import");
        t.setDaemon(true);
        t.start();
    }
}
