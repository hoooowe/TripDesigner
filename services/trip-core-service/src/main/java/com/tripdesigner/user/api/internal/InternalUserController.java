package com.tripdesigner.user.api.internal;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.user.api.vo.UserVo;
import com.tripdesigner.user.application.UserAppService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.bind.annotation.RequestParam;
import java.util.List;

@RestController
@RequestMapping("/internal/users")
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "trip.api.identity", name = "enabled",
        havingValue = "true", matchIfMissing = true)
public class InternalUserController {

    private final UserAppService userAppService;
    private final InternalRequestAuthenticator authenticator;

    @GetMapping("/{userId}")
    public Result<UserVo> findById(
            @PathVariable Long userId,
            @RequestHeader(value = "X-Internal-Token", required = false) String internalToken) {
        authenticator.verify(internalToken);
        return Result.success(userAppService.findById(userId));
    }

    @GetMapping
    public Result<List<UserVo>> findByIds(
            @RequestParam List<Long> ids,
            @RequestHeader(value = "X-Internal-Token", required = false) String internalToken) {
        authenticator.verify(internalToken);
        return Result.success(userAppService.findByIds(ids));
    }
}
