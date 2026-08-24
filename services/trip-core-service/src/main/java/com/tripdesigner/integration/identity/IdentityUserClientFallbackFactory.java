package com.tripdesigner.integration.identity;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.common.response.ResultCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cloud.openfeign.FallbackFactory;
import org.springframework.stereotype.Component;

@Slf4j
@Component
public class IdentityUserClientFallbackFactory implements FallbackFactory<IdentityUserClient> {

    @Override
    public IdentityUserClient create(Throwable cause) {
        return new IdentityUserClient() {
            @Override
            public Result<com.tripdesigner.user.api.vo.UserVo> findById(Long userId, String internalToken) {
                log.warn("identity-service user lookup degraded: userId={}, reason={}", userId, cause.getMessage());
                return Result.fail(ResultCode.SERVICE_UNAVAILABLE, "identity service temporarily unavailable");
            }

            @Override
            public Result<java.util.List<com.tripdesigner.user.api.vo.UserVo>> findByIds(
                    java.util.List<Long> ids, String internalToken) {
                log.warn("identity-service batch user lookup degraded: count={}, reason={}", ids.size(), cause.getMessage());
                return Result.fail(ResultCode.SERVICE_UNAVAILABLE, "identity service temporarily unavailable");
            }
        };
    }
}
