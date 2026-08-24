package com.tripdesigner.trip.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 行程分享 MyBatis Mapper 接口。
 * 对应 trip_shares 表。
 */
@Mapper
public interface TripShareMapper extends BaseMapper<TripSharePO> {
    @Update("""
            UPDATE trip_shares
            SET current_views = current_views + 1, version = version + 1
            WHERE share_token = #{token}
              AND status = 'ACTIVE'
              AND (expires_at IS NULL OR expires_at > CURRENT_TIMESTAMP)
              AND (max_views IS NULL OR current_views < max_views)
            """)
    int consumeView(@Param("token") String token);
}
