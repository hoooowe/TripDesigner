package com.tripdesigner.ai.trip.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class GenerateRequest {

    @Size(max = 2000, message = "prompt must be at most 2000 characters")
    private String prompt;

    /** 可选：传入已有对话 ID，使历史消息参与本次生成；为 null 则新建对话 */
    private Long conversationId;

    /** 可选：出发日期 */
    private LocalDate startDate;

    /** 可选：返回日期 */
    private LocalDate endDate;

    /** 目的地列表（支持多个城市） */
    private List<String> destinations;

    /** 预算（元） */
    private BigDecimal budget;

    /** 旅行风格偏好 */
    private List<String> travelStyles;

    /** 兴趣偏好 */
    private List<String> interests;

    /** 出行人数 */
    private Integer travelCount;

    /** 出行类型（如：家庭、情侣、独自、朋友） */
    private String travelType;
}
