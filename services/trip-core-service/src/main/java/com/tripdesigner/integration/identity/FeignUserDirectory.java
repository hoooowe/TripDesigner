package com.tripdesigner.integration.identity;

import com.tripdesigner.common.response.Result;
import com.tripdesigner.user.api.vo.UserVo;
import com.tripdesigner.user.domain.UserDirectory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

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

    @Override
    public Map<Long, UserSummary> findByIds(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) return Map.of();
        Result<java.util.List<UserVo>> result = identityUserClient.findByIds(
                userIds.stream().distinct().toList(), internalToken);
        java.util.List<UserVo> users = result.getCode() == 0 ? result.getData() : null;
        if (users == null) return Map.of();
        return users.stream().collect(Collectors.toMap(UserVo::getId,
                user -> new UserSummary(user.getId(), user.getEmail(), user.getNickname(), user.getStatus())));
    }
}
