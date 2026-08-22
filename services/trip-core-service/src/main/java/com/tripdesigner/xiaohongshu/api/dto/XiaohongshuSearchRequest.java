package com.tripdesigner.xiaohongshu.api.dto;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class XiaohongshuSearchRequest {
    @NotBlank
    private String keyword;

    @Builder.Default
    private Integer limit = 5;
}
