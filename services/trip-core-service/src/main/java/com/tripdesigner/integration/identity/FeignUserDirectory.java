package com.tripdesigner.integration.identity;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.user.api.vo.UserVo;
import com.tripdesigner.user.domain.UserDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;

@Component
@ConditionalOnProperty(prefix = "trip.clients.identity", name = "remote", havingValue = "true")
public class FeignUserDirectory implements UserDirectory {

    private final IdentityUserClient identityUserClient;
    private final String internalToken;

    public FeignUserDirectory(
            IdentityUserClient identityUserClient,
            @Value("${trip.internal.token}") String internalToken) {
        this.identityUserClient = identityUserClient;
        this.internalToken = internalToken;
    }

    @Override
    public Optional<UserSummary> findById(Long userId) {
        Result<UserVo> result = identityUserClient.findById(userId, internalToken);
        UserVo user = result.getCode() == 0 ? result.getData() : null;
        if (user == null) {
            return Optional.empty();
        }
        return Optional.of(new UserSummary(
                user.getId(), user.getEmail(), user.getNickname(), user.getStatus()));
    }
}
