package com.campus.trading.domain.comment;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface ItemCommentMapper extends BaseMapper<ItemCommentEntity> {

    @Update("UPDATE item_comments SET deleted = 1 WHERE id = #{id} AND deleted = 0")
    int softDelete(@Param("id") Long id);

    @Update("UPDATE item_comments SET deleted = 1 WHERE parent_id = #{parentId} AND deleted = 0")
    int softDeleteRepliesByParentId(@Param("parentId") Long parentId);
}
