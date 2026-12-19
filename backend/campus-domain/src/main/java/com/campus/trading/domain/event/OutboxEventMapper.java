package com.campus.trading.domain.event;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

public interface OutboxEventMapper extends BaseMapper<OutboxEventEntity> {

    @Select("""
            SELECT * FROM outbox_events
            WHERE status = 'PENDING'
              AND (retry_count = 0 OR updated_at <= DATE_SUB(#{now}, INTERVAL LEAST(300, POW(2, retry_count) * 5) SECOND))
            ORDER BY execute_at ASC, id ASC
            LIMIT #{limit}
            """)
    List<OutboxEventEntity> findPendingBatch(@Param("now") LocalDateTime now, @Param("limit") int limit);

    @Update("""
            UPDATE outbox_events
            SET status = 'SENT',
                last_error = NULL
            WHERE id = #{id}
              AND status = 'PENDING'
            """)
    int markSent(@Param("id") Long id);

    @Update("""
            UPDATE outbox_events
            SET status = CASE WHEN retry_count + 1 >= #{maxRetries} THEN 'FAILED' ELSE 'PENDING' END,
                retry_count = retry_count + 1,
                last_error = #{lastError}
            WHERE id = #{id}
              AND status = 'PENDING'
            """)
    int markRetryOrFailed(@Param("id") Long id, @Param("maxRetries") int maxRetries, @Param("lastError") String lastError);
}
