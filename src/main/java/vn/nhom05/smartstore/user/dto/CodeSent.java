package vn.nhom05.smartstore.user.dto;

public record CodeSent(
        String channel, String target, long expiresInSeconds, long resendInSeconds, String revealedCode) {}
