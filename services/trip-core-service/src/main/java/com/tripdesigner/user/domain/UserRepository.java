package com.tripdesigner.user.domain;

import java.util.Optional;
import java.util.List;

/**
 * 用户仓储接口。
 */
public interface UserRepository {
    User save(User user);
    Optional<User> findById(Long id);
    List<User> findByIds(List<Long> ids);
    Optional<User> findByEmail(String email);
    boolean existsByEmail(String email);
}
