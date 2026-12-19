package com.campus.trading.domain.item;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

public interface ItemMapper extends BaseMapper<ItemEntity> {

    @Update("UPDATE items SET view_count = view_count + #{delta} WHERE id = #{itemId}")
    int incrementViewCount(@Param("itemId") Long itemId, @Param("delta") long delta);

    @Update("""
            UPDATE items
            SET status = CASE WHEN stock - #{quantity} = 0 THEN 'LOCKED' ELSE status END,
                stock = stock - #{quantity},
                locked_stock = locked_stock + #{quantity},
                version = version + 1
            WHERE id = #{itemId}
              AND status = 'ON_SALE'
              AND stock >= #{quantity}
              AND version = #{expectedVersion}
            """)
    int deductStockForOrder(
            @Param("itemId") Long itemId,
            @Param("quantity") int quantity,
            @Param("expectedVersion") Integer expectedVersion
    );

    @Update("""
            UPDATE items
            SET status = CASE WHEN status = 'LOCKED' THEN 'ON_SALE' ELSE status END,
                stock = stock + #{quantity},
                locked_stock = locked_stock - #{quantity},
                version = version + 1
            WHERE id = #{itemId}
              AND locked_stock >= #{quantity}
            """)
    int releaseLockedStock(@Param("itemId") Long itemId, @Param("quantity") int quantity);

    @Update("""
            UPDATE items
            SET status = CASE WHEN stock = 0 AND locked_stock - #{quantity} = 0 AND status IN ('LOCKED', 'ON_SALE', 'OFF_SHELF') THEN 'SOLD' ELSE status END,
                locked_stock = locked_stock - #{quantity},
                version = version + 1
            WHERE id = #{itemId}
              AND locked_stock >= #{quantity}
            """)
    int consumeLockedStockOnComplete(@Param("itemId") Long itemId, @Param("quantity") int quantity);

    @Select("""
            SELECT id FROM items
            WHERE seller_id = #{sellerId}
              AND status IN ('ON_SALE', 'LOCKED')
            ORDER BY id ASC
            FOR UPDATE
            """)
    List<Long> findActiveItemIdsBySellerForUpdate(@Param("sellerId") Long sellerId);

    @Update("""
            UPDATE items
            SET status = 'OFF_SHELF',
                version = version + 1
            WHERE seller_id = #{sellerId}
              AND status IN ('ON_SALE', 'LOCKED')
            """)
    int offShelfActiveItemsBySeller(@Param("sellerId") Long sellerId);

    @Update("""
            UPDATE items
            SET status = 'REMOVED',
                version = version + 1
            WHERE id = #{itemId}
              AND status NOT IN ('REMOVED', 'SOLD')
            """)
    int forceRemoveItem(@Param("itemId") Long itemId);

    @Update("""
            UPDATE items
            SET category_id = #{categoryId},
                college_id = #{collegeId,jdbcType=BIGINT},
                pickup_point_id = #{pickupPointId,jdbcType=BIGINT},
                pickup_location = #{pickupLocation,jdbcType=VARCHAR},
                title = #{title},
                description = #{description},
                price = #{price},
                original_price = #{originalPrice,jdbcType=DECIMAL},
                item_condition = #{itemCondition},
                stock = #{stock},
                cover_image_key = #{coverImageKey,jdbcType=VARCHAR},
                updated_at = #{updatedAt},
                version = version + 1
            WHERE id = #{itemId}
              AND version = #{expectedVersion}
            """)
    int updateEditableFields(
            @Param("itemId") Long itemId,
            @Param("categoryId") Long categoryId,
            @Param("collegeId") Long collegeId,
            @Param("pickupPointId") Long pickupPointId,
            @Param("pickupLocation") String pickupLocation,
            @Param("title") String title,
            @Param("description") String description,
            @Param("price") BigDecimal price,
            @Param("originalPrice") BigDecimal originalPrice,
            @Param("itemCondition") ItemCondition itemCondition,
            @Param("stock") Integer stock,
            @Param("coverImageKey") String coverImageKey,
            @Param("updatedAt") LocalDateTime updatedAt,
            @Param("expectedVersion") Integer expectedVersion
    );
}
