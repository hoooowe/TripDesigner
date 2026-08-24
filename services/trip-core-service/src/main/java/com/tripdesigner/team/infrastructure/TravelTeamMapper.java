package com.tripdesigner.team.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface TravelTeamMapper extends BaseMapper<TravelTeamPO> {

    @Update("""
            UPDATE travel_teams
            SET current_members = current_members + 1,
                status = CASE WHEN current_members + 1 >= max_members THEN 'FULL' ELSE status END,
                updated_at = CURRENT_TIMESTAMP,
                version = version + 1
            WHERE id = #{teamId} AND status = 'OPEN' AND current_members < max_members
            """)
    int reserveMemberSlot(@Param("teamId") Long teamId);

    @Update("""
            UPDATE travel_teams
            SET current_members = GREATEST(1, current_members - 1),
                status = CASE WHEN status = 'FULL' THEN 'OPEN' ELSE status END,
                updated_at = CURRENT_TIMESTAMP,
                version = version + 1
            WHERE id = #{teamId}
            """)
    int releaseMemberSlot(@Param("teamId") Long teamId);
}
