package com.intelligentallocator.web;

import com.intelligentallocator.dto.CatalogDtos.CatalogInfoOut;
import com.intelligentallocator.dto.CatalogDtos.ExtractIn;
import com.intelligentallocator.dto.CatalogDtos.ExtractedSkillOut;
import com.intelligentallocator.dto.CatalogDtos.SkillDetailOut;
import com.intelligentallocator.dto.CatalogDtos.SkillHitOut;
import com.intelligentallocator.exception.ApiException;
import com.intelligentallocator.service.CatalogService;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/catalog")
public class CatalogController {
    private final CatalogService catalog;

    public CatalogController(CatalogService catalog) { this.catalog = catalog; }

    @GetMapping("/info")
    public CatalogInfoOut info() { return catalog.info(); }

    @GetMapping("/skills/search") @RateLimit(value = "search", perMinute = 300)
    public List<SkillHitOut> search(@RequestParam String q, @RequestParam(defaultValue = "10") int limit, @RequestParam(required = false) String kind) {
        if (q.length() < 2 || q.length() > 100) throw ApiException.unprocessable("q: must be 2 to 100 characters");
        if (kind != null && !kind.matches("technology|knowledge|skill")) throw ApiException.unprocessable("kind: must be technology, knowledge or skill");
        return catalog.search(q, Q.range("limit", limit, 1, 25), kind);
    }

    @GetMapping("/skills/{id}")
    public SkillDetailOut detail(@PathVariable long id) { return catalog.detail(id); }

    @PostMapping("/extract") @RateLimit(value = "extract", perMinute = 60)
    public List<ExtractedSkillOut> extract(@Valid @RequestBody ExtractIn in) { return catalog.extract(in.text()); }
}
