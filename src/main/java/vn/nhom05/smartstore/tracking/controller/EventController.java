package vn.nhom05.smartstore.tracking.controller;

import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.common.SessionKey;
import vn.nhom05.smartstore.tracking.dto.EventBatchRequest;
import vn.nhom05.smartstore.tracking.dto.EventBatchResult;
import vn.nhom05.smartstore.tracking.dto.EventHistoryItem;
import vn.nhom05.smartstore.tracking.service.EventService;
import vn.nhom05.smartstore.user.service.AccountService;

@RestController
@RequestMapping("/api/v1")
public class EventController {
    private final EventService events;
    private final AccountService accounts;

    public EventController(EventService events, AccountService accounts) {
        this.events = events;
        this.accounts = accounts;
    }

    @PostMapping("/events")
    public EventBatchResult record(@Valid @RequestBody EventBatchRequest batch, HttpSession session) {
        return events.record(accounts.optionalId(), SessionKey.of(session), batch);
    }

    @GetMapping("/me/events")
    public List<EventHistoryItem> history(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "50") int size) {
        return events.history(accounts.currentId(), page, size);
    }
}
