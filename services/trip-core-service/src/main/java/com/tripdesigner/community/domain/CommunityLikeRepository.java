package com.tripdesigner.community.domain;

import java.util.Optional;
import java.util.Collection;
import java.util.Set;

public interface CommunityLikeRepository {
    CommunityLike save(CommunityLike like);
    Optional<CommunityLike> findByUserAndTarget(Long userId, Long targetId, LikeTargetType targetType);
    void delete(Long userId, Long targetId, LikeTargetType targetType);
    boolean exists(Long userId, Long targetId, LikeTargetType targetType);
    Set<Long> findExistingTargets(Long userId, Collection<Long> targetIds, LikeTargetType targetType);
}
