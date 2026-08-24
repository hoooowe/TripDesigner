package com.tripdesigner.community.domain;

import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.Set;

public interface CommunityFavoriteRepository {
    CommunityFavorite save(CommunityFavorite favorite);
    Optional<CommunityFavorite> findByUserAndPost(Long userId, Long postId);
    List<CommunityFavorite> findByUserId(Long userId);
    void delete(Long userId, Long postId);
    boolean exists(Long userId, Long postId);
    Set<Long> findExistingPosts(Long userId, Collection<Long> postIds);
}
