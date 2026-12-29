package vn.nhom05.smartstore.chatbot.controller;

import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import vn.nhom05.smartstore.chatbot.dto.ChatMessage;
import vn.nhom05.smartstore.chatbot.dto.ConversationCreated;
import vn.nhom05.smartstore.chatbot.dto.ConversationSummary;
import vn.nhom05.smartstore.chatbot.dto.CreateConversationRequest;
import vn.nhom05.smartstore.chatbot.dto.MessageRequest;
import vn.nhom05.smartstore.chatbot.service.ChatService;
import vn.nhom05.smartstore.user.service.AccountService;

@RestController
@RequestMapping("/api/v1/conversations")
public class ChatController {
    private final ChatService chats;
    private final AccountService accounts;

    public ChatController(ChatService chats, AccountService accounts) {
        this.chats = chats;
        this.accounts = accounts;
    }

    @PostMapping
    public ConversationCreated create(@Valid @RequestBody CreateConversationRequest body) {
        return chats.create(accounts.currentId(), body.title());
    }

    /** Gọi khi mở khung chat hoặc trang Trợ lý AI; trả ngay, không chờ AI. */
    @PostMapping("/warm-up")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void warmUp() {
        chats.warmUp();
    }

    @GetMapping
    public List<ConversationSummary> list(
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "100") int size) {
        return chats.conversations(accounts.currentId(), page, size);
    }

    @GetMapping("/{id}/messages")
    public List<ChatMessage> messages(@PathVariable UUID id) {
        return chats.messages(accounts.currentId(), id);
    }

    @PostMapping("/{id}/messages")
    public List<ChatMessage> send(@PathVariable UUID id, @Valid @RequestBody MessageRequest body) {
        return chats.send(accounts.currentId(), id, body.content());
    }
}
