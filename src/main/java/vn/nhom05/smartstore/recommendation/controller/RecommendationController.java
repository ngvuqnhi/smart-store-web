package vn.nhom05.smartstore.recommendation.controller;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.common.SessionKey;
import vn.nhom05.smartstore.recommendation.dto.RecommendationDetail;
import vn.nhom05.smartstore.recommendation.dto.RecommendationRequest;
import vn.nhom05.smartstore.recommendation.dto.RecommendationResponse;
import vn.nhom05.smartstore.recommendation.dto.RecommendationSummary;
import vn.nhom05.smartstore.recommendation.service.RecommendationService;
import vn.nhom05.smartstore.user.service.AccountService;

@RestController
@RequestMapping("/api/v1/recommendations")
public class RecommendationController {
    private final RecommendationService recommendations;
    private final AccountService accounts;

    public RecommendationController(RecommendationService recommendations, AccountService accounts) {
        this.recommendations = recommendations;
        this.accounts = accounts;
    }

    @PostMapping
    public RecommendationResponse create(@Valid @RequestBody RecommendationRequest body, HttpSession session) {
        return recommendations.create(accounts.optionalId(), SessionKey.of(session), body);
    }

    @GetMapping
    public List<RecommendationSummary> history(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size) {
        return recommendations.history(accounts.currentId(), page, size);
    }

    @GetMapping("/{id}")
    public RecommendationDetail detail(@PathVariable UUID id) {
        return recommendations.detail(id, accounts.currentId());
    }
}
