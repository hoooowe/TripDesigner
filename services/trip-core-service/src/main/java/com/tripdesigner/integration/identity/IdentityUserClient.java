package com.tripdesigner.integration.identity;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.user.api.vo.UserVo;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import java.util.List;

@FeignClient(
        name = "trip-identity-service",
        contextId = "identityUserClient",
        fallbackFactory = IdentityUserClientFallbackFactory.class)
public interface IdentityUserClient {

    @GetMapping("/internal/users/{userId}")
    Result<UserVo> findById(
            @PathVariable("userId") Long userId,
            @RequestHeader("X-Internal-Token") String internalToken);

    @GetMapping("/internal/users")
    Result<List<UserVo>> findByIds(
            @RequestParam("ids") List<Long> ids,
            @RequestHeader("X-Internal-Token") String internalToken);
}
