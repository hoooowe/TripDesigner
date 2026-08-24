package com.tripdesigner.community.infrastructure;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

@Mapper
public interface CommunityPostMapper extends BaseMapper<CommunityPostPO> {
    @Update("UPDATE community_posts SET view_count = view_count + 1, version = version + 1 WHERE id = #{id}")
    int incrementViewCount(@Param("id") Long id);

    @Update("UPDATE community_posts SET like_count = GREATEST(0, like_count + #{delta}), version = version + 1 WHERE id = #{id}")
    int adjustLikeCount(@Param("id") Long id, @Param("delta") int delta);

    @Update("UPDATE community_posts SET comment_count = GREATEST(0, comment_count + #{delta}), version = version + 1 WHERE id = #{id}")
    int adjustCommentCount(@Param("id") Long id, @Param("delta") int delta);

    @Update("UPDATE community_posts SET favorite_count = GREATEST(0, favorite_count + #{delta}), version = version + 1 WHERE id = #{id}")
    int adjustFavoriteCount(@Param("id") Long id, @Param("delta") int delta);
}
