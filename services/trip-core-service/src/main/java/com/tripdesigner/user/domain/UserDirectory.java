package com.tripdesigner.user.domain;

import java.util.Optional;
import java.util.Collection;
import java.util.Map;

/**
 * 面向其他业务域的用户目录端口。
 *
 * local 模式直接读取本地仓储；cloud 模式通过 OpenFeign 调用 identity-service，
 * 从而避免社区和组队服务跨边界直接访问 users 表。
 */
public interface UserDirectory {

    Optional<UserSummary> findById(Long userId);
    Map<Long, UserSummary> findByIds(Collection<Long> userIds);

    record UserSummary(Long id, String email, String nickname, String status) {
    }
}
