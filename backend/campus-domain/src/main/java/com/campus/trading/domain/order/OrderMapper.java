package com.campus.trading.domain.order;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;
import java.util.List;

public interface OrderMapper extends BaseMapper<OrderEntity> {

    @Update("""
            UPDATE orders
            SET status = 'MEETUP_PENDING',
                pickup_point_id = #{pickupPointId,jdbcType=BIGINT},
                pickup_location = #{pickupLocation,jdbcType=VARCHAR},
                meetup_time_note = #{meetupTimeNote,jdbcType=VARCHAR},
                meetup_expire_at = #{meetupExpireAt},
                version = version + 1
            WHERE id = #{orderId}
              AND seller_id = #{sellerId}
              AND status = 'PENDING_CONFIRM'
              AND version = #{expectedVersion}
            """)
    int confirmOrder(
            @Param("orderId") Long orderId,
            @Param("sellerId") Long sellerId,
            @Param("pickupPointId") Long pickupPointId,
            @Param("pickupLocation") String pickupLocation,
            @Param("meetupTimeNote") String meetupTimeNote,
            @Param("meetupExpireAt") LocalDateTime meetupExpireAt,
            @Param("expectedVersion") Integer expectedVersion
    );

    @Update("""
            UPDATE orders
            SET status = 'CANCELLED',
                cancel_reason = #{cancelReason},
                cancelled_at = #{cancelledAt},
                version = version + 1
            WHERE id = #{orderId}
              AND status = 'PENDING_CONFIRM'
              AND version = #{expectedVersion}
            """)
    int cancelPendingOrder(
            @Param("orderId") Long orderId,
            @Param("cancelReason") String cancelReason,
            @Param("cancelledAt") LocalDateTime cancelledAt,
            @Param("expectedVersion") Integer expectedVersion
    );

    @Update("""
            UPDATE orders
            SET status = 'CANCELLED',
                cancel_reason = #{cancelReason},
                cancelled_at = #{now},
                version = version + 1
            WHERE id = #{orderId}
              AND status = 'PENDING_CONFIRM'
              AND confirm_expire_at <= #{now}
            """)
    int cancelExpiredPendingOrder(
            @Param("orderId") Long orderId,
            @Param("cancelReason") String cancelReason,
            @Param("now") LocalDateTime now
    );

    @Update("""
            UPDATE orders
            SET status = 'COMPLETED',
                completed_at = #{completedAt},
                cancel_requested_by = NULL,
                cancel_reason = NULL,
                cancel_requested_at = NULL,
                version = version + 1
            WHERE id = #{orderId}
              AND status = 'MEETUP_PENDING'
              AND version = #{expectedVersion}
            """)
    int completeMeetupOrder(
            @Param("orderId") Long orderId,
            @Param("completedAt") LocalDateTime completedAt,
            @Param("expectedVersion") Integer expectedVersion
    );

    @Update("""
            UPDATE orders
            SET cancel_requested_by = #{actorId},
                cancel_reason = #{cancelReason},
                cancel_requested_at = #{requestedAt},
                version = version + 1
            WHERE id = #{orderId}
              AND status = 'MEETUP_PENDING'
              AND cancel_requested_by IS NULL
              AND version = #{expectedVersion}
            """)
    int requestMeetupCancel(
            @Param("orderId") Long orderId,
            @Param("actorId") Long actorId,
            @Param("cancelReason") String cancelReason,
            @Param("requestedAt") LocalDateTime requestedAt,
            @Param("expectedVersion") Integer expectedVersion
    );

    @Update("""
            UPDATE orders
            SET status = 'CANCELLED',
                cancelled_at = #{cancelledAt},
                version = version + 1
            WHERE id = #{orderId}
              AND status = 'MEETUP_PENDING'
              AND cancel_requested_by IS NOT NULL
              AND cancel_requested_by <> #{approverId}
              AND version = #{expectedVersion}
            """)
    int approveMeetupCancel(
            @Param("orderId") Long orderId,
            @Param("approverId") Long approverId,
            @Param("cancelledAt") LocalDateTime cancelledAt,
            @Param("expectedVersion") Integer expectedVersion
    );

    @Update("""
            UPDATE orders
            SET cancel_requested_by = NULL,
                cancel_reason = NULL,
                cancel_requested_at = NULL,
                version = version + 1
            WHERE id = #{orderId}
              AND status = 'MEETUP_PENDING'
              AND cancel_requested_by IS NOT NULL
              AND cancel_requested_by <> #{rejectorId}
              AND version = #{expectedVersion}
            """)
    int rejectMeetupCancel(
            @Param("orderId") Long orderId,
            @Param("rejectorId") Long rejectorId,
            @Param("expectedVersion") Integer expectedVersion
    );

    @Update("""
            UPDATE orders
            SET status = 'CANCELLED',
                cancel_requested_by = NULL,
                cancel_requested_at = NULL,
                cancel_reason = #{cancelReason},
                cancelled_at = #{now},
                version = version + 1
            WHERE id = #{orderId}
              AND status = 'MEETUP_PENDING'
              AND meetup_expire_at <= #{now}
            """)
    int cancelExpiredMeetupOrder(
            @Param("orderId") Long orderId,
            @Param("cancelReason") String cancelReason,
            @Param("now") LocalDateTime now
    );

    @Select("""
            SELECT * FROM orders
            WHERE id > #{afterId}
              AND ((status = 'PENDING_CONFIRM' AND confirm_expire_at <= #{now})
                OR (status = 'MEETUP_PENDING' AND meetup_expire_at <= #{now}))
            ORDER BY id ASC
            LIMIT #{limit}
            """)
    List<OrderEntity> findExpiredOrders(
            @Param("afterId") Long afterId,
            @Param("now") LocalDateTime now,
            @Param("limit") int limit
    );

    @Select("""
            SELECT * FROM orders
            WHERE (buyer_id = #{userId} OR seller_id = #{userId})
              AND status IN ('PENDING_CONFIRM', 'MEETUP_PENDING')
            ORDER BY id ASC
            FOR UPDATE
            """)
    List<OrderEntity> findActiveOrdersByUserForUpdate(@Param("userId") Long userId);

    @Select("""
            SELECT * FROM orders
            WHERE item_id = #{itemId}
              AND status IN ('PENDING_CONFIRM', 'MEETUP_PENDING')
            ORDER BY id ASC
            FOR UPDATE
            """)
    List<OrderEntity> findActiveOrdersByItemForUpdate(@Param("itemId") Long itemId);

    @Update("""
            UPDATE orders
            SET status = 'CANCELLED',
                cancel_requested_by = NULL,
                cancel_requested_at = NULL,
                cancel_reason = #{cancelReason},
                cancelled_at = #{now},
                version = version + 1
            WHERE id = #{orderId}
              AND status IN ('PENDING_CONFIRM', 'MEETUP_PENDING')
            """)
    int forceCancelActiveOrder(
            @Param("orderId") Long orderId,
            @Param("cancelReason") String cancelReason,
            @Param("now") LocalDateTime now
    );
}
