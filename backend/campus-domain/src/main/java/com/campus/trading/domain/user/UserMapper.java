package com.campus.trading.domain.user;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

public interface UserMapper extends BaseMapper<UserEntity> {

    @Update("UPDATE users SET credit_score = LEAST(150, GREATEST(0, credit_score + #{delta})) WHERE id = #{userId}")
    int adjustCreditScore(@Param("userId") Long userId, @Param("delta") int delta);

    @Update("UPDATE users SET credit_score = LEAST(150, GREATEST(0, credit_score + #{creditDelta})), " +
            "positive_reviews = positive_reviews + #{positiveIncrement}, " +
            "total_reviews = total_reviews + 1 " +
            "WHERE id = #{userId}")
    int applyReviewMetrics(
            @Param("userId") Long userId,
            @Param("creditDelta") int creditDelta,
            @Param("positiveIncrement") int positiveIncrement
    );
}
