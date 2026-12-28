package com.tidewater.outcome.api;

import com.tidewater.business.MemberBusinessService;
import com.tidewater.security.TenantPrincipal;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public record OutcomeController(MemberBusinessService members) {
    public record OutcomeRequest(UUID memberId, @Schema(maxLength = 128) String idempotencyKey,
            @Schema(allowableValues = {"reached", "voicemail", "no_answer", "wrong_number", "declined", "scheduled"})
            String outcomeType, Instant occurredAt) {}
    public record OutcomeResponse(UUID outcomeId, boolean replayed) {}

    @PostMapping(path = "/api/v1/outcomes", consumes = "application/json", produces = "application/json")
    public OutcomeResponse record(@AuthenticationPrincipal TenantPrincipal principal, @RequestBody OutcomeRequest request) {
        var event = members.outcome(principal.tenantId(), request.memberId(), request.idempotencyKey(),
                request.outcomeType(), request.occurredAt());
        return new OutcomeResponse((UUID) event.get("outcomeId"), (boolean) event.get("replayed"));
    }
}

