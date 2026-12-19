package com.campus.trading.domain.report;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

public interface ReportMapper extends BaseMapper<ReportEntity> {

    @Update("""
            UPDATE reports
            SET status = #{status},
                handled_by = #{handledBy},
                resolution_note = #{resolutionNote},
                handled_at = #{handledAt}
            WHERE id = #{id}
              AND status = 'PENDING'
            """)
    int markHandledConditionally(
            @Param("id") Long id,
            @Param("status") String status,
            @Param("handledBy") Long handledBy,
            @Param("resolutionNote") String resolutionNote,
            @Param("handledAt") LocalDateTime handledAt
    );
}
