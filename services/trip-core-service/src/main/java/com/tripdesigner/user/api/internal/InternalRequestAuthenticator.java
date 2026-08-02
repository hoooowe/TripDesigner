package com.tripdesigner.user.api.internal;

import com.tripdesigner.common.exception.BizException;
import com.tripdesigner.common.response.ResultCode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * 内部服务接口的共享密钥校验。
 *
 * 外部 JWT 不应在服务间复用；网关也不会路由 /internal/**。
 * 生产环境必须通过 INTERNAL_SERVICE_TOKEN 注入高熵密钥。
 */
@Component
public class InternalRequestAuthenticator {

    private final byte[] expectedToken;

    public InternalRequestAuthenticator(@Value("${trip.internal.token}") String token) {
        this.expectedToken = token.getBytes(StandardCharsets.UTF_8);
    }

    public void verify(String actualToken) {
        byte[] actual = actualToken == null
                ? new byte[0]
                : actualToken.getBytes(StandardCharsets.UTF_8);
        if (!MessageDigest.isEqual(expectedToken, actual)) {
            throw new BizException(ResultCode.PERMISSION_DENIED, "invalid internal service token");
        }
    }
}
