package com.tidewater.worklist.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.tidewater.business.MemberBusinessService;
import com.tidewater.member.api.MemberResponse;
import com.tidewater.member.api.SearchRequest;
import com.tidewater.security.TenantPrincipal;
import java.util.List;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

@RestController
public record WorklistController(MemberBusinessService members, ObjectMapper mapper) {
    @PostMapping(path = "/api/v1/worklists/search", consumes = "application/json", produces = "application/json")
    public List<MemberResponse> search(@AuthenticationPrincipal TenantPrincipal principal, @RequestBody SearchRequest request) {
        return members.search(principal.tenantId(), request.careManager(), request.limit(), request.offset(), true)
                .stream().map(row -> mapper.convertValue(row, MemberResponse.class)).toList();
    }
}

