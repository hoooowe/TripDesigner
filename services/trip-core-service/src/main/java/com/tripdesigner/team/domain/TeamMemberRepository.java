package com.tripdesigner.team.domain;

import java.util.List;
import java.util.Optional;
import java.util.Collection;
import java.util.Set;

public interface TeamMemberRepository {
    TeamMember save(TeamMember member);
    Optional<TeamMember> findByTeamAndUser(Long teamId, Long userId);
    List<TeamMember> findByTeamId(Long teamId);
    List<TeamMember> findByUserId(Long userId);
    void deleteByTeamIdAndUserId(Long teamId, Long userId);
    int countByTeamId(Long teamId);
    Set<Long> findTeamIdsByUser(Long userId, Collection<Long> teamIds);
}
