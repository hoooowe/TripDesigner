package com.tripdesigner.user.infrastructure;

import com.tripdesigner.user.domain.UserDirectory;
import com.tripdesigner.user.domain.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Optional;
import java.util.Collection;
import java.util.Map;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "trip.clients.identity", name = "remote",
        havingValue = "false", matchIfMissing = true)
public class LocalUserDirectory implements UserDirectory {

    private final UserRepository userRepository;

    @Override
    public Optional<UserSummary> findById(Long userId) {
        return userRepository.findById(userId)
                .map(user -> new UserSummary(
                        user.getId(),
                        user.getEmail(),
                        user.getNickname(),
                        user.getStatus() == null ? null : user.getStatus().name()));
    }

    @Override
    public Map<Long, UserSummary> findByIds(Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty()) return Map.of();
        return userRepository.findByIds(userIds.stream().distinct().toList()).stream()
                .map(user -> new UserSummary(user.getId(), user.getEmail(), user.getNickname(),
                        user.getStatus() == null ? null : user.getStatus().name()))
                .collect(Collectors.toMap(UserSummary::id, summary -> summary));
    }
}
