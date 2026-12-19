package com.campus.trading.domain.item;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface ItemMapper extends BaseMapper<ItemEntity> {

    @Update("UPDATE items SET view_count = view_count + #{delta} WHERE id = #{itemId}")
    int incrementViewCount(@Param("itemId") Long itemId, @Param("delta") long delta);
}
