package vn.nhom05.smartstore.user.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record ProfileRequest(@Size(max = 160) String fullName, @NotNull Boolean trackingOptOut) {}
