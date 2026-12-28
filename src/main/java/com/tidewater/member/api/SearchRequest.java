package com.tidewater.member.api;

import com.tidewater.business.BusinessException;
import io.swagger.v3.oas.annotations.media.Schema;

public record SearchRequest(@Schema(maxLength = 256) String careManager,
        @Schema(minimum = "1", maximum = "100", defaultValue = "25") Integer limit,
        @Schema(minimum = "0", maximum = "100000", defaultValue = "0") Integer offset) {
    public SearchRequest {
        limit = limit == null ? 25 : limit;
        offset = offset == null ? 0 : offset;
        if (careManager == null || careManager.isBlank() || careManager.length() > 256
                || limit < 1 || limit > 100 || offset < 0 || offset > 100000) {
            throw new BusinessException(400, "INVALID_SEARCH");
        }
    }
}

