package com.tidewater.member.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewater.business.BusinessException;
import com.tidewater.business.MemberBusinessService;
import com.tidewater.security.TenantPrincipal;
import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping(path = "/api/v1/members", produces = "application/json")
public record MemberController(MemberBusinessService members, ObjectMapper mapper) {
    @Schema(description = "Supply exactly one member identifier.")
    public record LookupRequest(UUID memberId, @Schema(maxLength = 256) String sourceMemberId) {
        public LookupRequest {
            if ((memberId == null) == (sourceMemberId == null)
                    || sourceMemberId != null && (sourceMemberId.isBlank() || sourceMemberId.length() > 256)) {
                throw new BusinessException(400, "INVALID_LOOKUP");
            }
        }
    }

    @PostMapping(path = "/lookup", consumes = "application/json")
    public MemberResponse lookup(@AuthenticationPrincipal TenantPrincipal principal, @RequestBody LookupRequest request) {
        var member = members.lookup(principal.tenantId(), request.memberId(), request.sourceMemberId());
        return mapper.convertValue(member, MemberResponse.class);
    }

    @PostMapping(path = "/search", consumes = "application/json")
    public List<MemberResponse> search(@AuthenticationPrincipal TenantPrincipal principal, @RequestBody SearchRequest request) {
        return members.search(principal.tenantId(), request.careManager(), request.limit(), request.offset(), false)
                .stream().map(row -> mapper.convertValue(row, MemberResponse.class)).toList();
    }
}

