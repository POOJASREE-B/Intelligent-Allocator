package com.intelligentallocator.web;

import com.intelligentallocator.service.MatchingService;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/ranking-model")
public class RankingController {
    private final MatchingService matching;

    public RankingController(MatchingService matching) { this.matching = matching; }

    /** The ranking model's card: what it is, how the score is built, and what it cannot tell you. */
    @GetMapping
    public Map<String, Object> card() { return matching.modelCard(); }
}
