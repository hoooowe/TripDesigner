package com.tripdesigner.community.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CommunityCommentMapper extends BaseMapper<CommunityCommentPO> {
    @Update("UPDATE community_comments SET like_count = GREATEST(0, like_count + #{delta}), version = version + 1 WHERE id = #{id}")
    int adjustLikeCount(@Param("id") Long id, @Param("delta") int delta);
}
