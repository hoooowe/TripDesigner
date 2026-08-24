package com.tripdesigner.team.domain;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface TravelTeamRepository {
    TravelTeam save(TravelTeam team);
    Optional<TravelTeam> findById(Long id);
    List<TravelTeam> findByIds(List<Long> ids);
    List<TravelTeam> findOpen(int page, int size);
    long countOpen();
    List<TravelTeam> findByCreator(Long userId);
    List<TravelTeam> findByDestination(String destination, int page, int size);
    /** 按目的地+日期范围匹配队伍（日期重叠） */
    List<TravelTeam> findMatches(String destination, LocalDate startDate, LocalDate endDate);
    /** Atomically reserves one member slot; false means closed or full. */
    boolean reserveMemberSlot(Long teamId);
    /** Atomically releases one member slot. */
    void releaseMemberSlot(Long teamId);
    void deleteById(Long id);
}
