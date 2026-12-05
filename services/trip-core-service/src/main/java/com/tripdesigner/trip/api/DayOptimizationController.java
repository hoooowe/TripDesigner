package com.tripdesigner.trip.api;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.common.response.ResultCode;
import com.tripdesigner.trip.api.dto.DayOptimizationRequest;
import com.tripdesigner.trip.api.vo.DayOptimizationPreview;
import com.tripdesigner.trip.application.DayOptimizationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequiredArgsConstructor
@RequestMapping("/trips/{tripId}/days/{dayId}/optimization")
public class DayOptimizationController {
    private final DayOptimizationService service;

    @ExceptionHandler(HttpMessageNotReadableException.class)
    @ResponseStatus(HttpStatus.BAD_REQUEST)
    public Result<Void> invalidRequestBody() {
        return Result.fail(ResultCode.COMMON_BAD_REQUEST, "请求格式无效，调整时段请使用 HH:mm 格式。");
    }

    @PostMapping("/preview")
    public Result<DayOptimizationPreview> preview(@PathVariable Long tripId, @PathVariable Long dayId,
                                                  @Valid @RequestBody DayOptimizationRequest request) {
        return Result.success(service.preview(tripId, dayId, request));
    }

    @PostMapping("/{previewId}/confirm")
    public Result<Void> confirm(@PathVariable Long tripId, @PathVariable Long dayId, @PathVariable UUID previewId) {
        service.confirm(tripId, dayId, previewId);
        return Result.success();
    }
}
