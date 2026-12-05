package com.ticketing.dto;

import jakarta.validation.constraints.*;

import java.time.Instant;

public record EventRequest(
        @NotBlank @Size(max = 200) String title,
        @NotBlank @Size(max = 200) String venue,
        @NotNull Instant startsAt,
        @NotNull Instant endsAt,
        @NotNull @Min(1) @Max(1_000_000) Integer capacity) {
}
