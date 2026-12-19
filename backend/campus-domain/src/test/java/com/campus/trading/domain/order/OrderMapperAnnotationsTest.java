package com.campus.trading.domain.order;

import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.annotation.Version;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.trading.domain.event.OutboxEventEntity;
import com.campus.trading.domain.event.OutboxEventMapper;
import com.campus.trading.domain.item.ItemMapper;
import com.campus.trading.domain.user.UserMapper;
import org.apache.ibatis.annotations.Update;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

class OrderMapperAnnotationsTest {

    @Test
    void orderAndOutboxEntitiesMapToFlywayTablesWithOptimisticVersion() throws Exception {
        assertThat(OrderEntity.class.getAnnotation(TableName.class).value()).isEqualTo("orders");
        Field versionField = OrderEntity.class.getDeclaredField("version");
        assertThat(versionField.getAnnotation(Version.class)).isNotNull();

        assertThat(OutboxEventEntity.class.getAnnotation(TableName.class).value()).isEqualTo("outbox_events");
        assertThat(BaseMapper.class.isAssignableFrom(OrderMapper.class)).isTrue();
        assertThat(BaseMapper.class.isAssignableFrom(OutboxEventMapper.class)).isTrue();
    }

    @Test
    void itemOrderAndUserMappersDeclareAtomicConditionalSqlStatements() throws Exception {
        Method deduct = ItemMapper.class.getMethod("deductStockForOrder", Long.class, int.class, Integer.class);
        String deductSql = String.join(" ", deduct.getAnnotation(Update.class).value());
        assertThat(deductSql)
                .contains("stock = stock - #{quantity}")
                .contains("locked_stock = locked_stock + #{quantity}")
                .contains("status = 'ON_SALE'")
                .contains("stock >= #{quantity}")
                .contains("version = #{expectedVersion}");

        Method release = ItemMapper.class.getMethod("releaseLockedStock", Long.class, int.class);
        String releaseSql = String.join(" ", release.getAnnotation(Update.class).value());
        assertThat(releaseSql)
                .contains("stock = stock + #{quantity}")
                .contains("locked_stock = locked_stock - #{quantity}")
                .contains("CASE WHEN status = 'LOCKED' THEN 'ON_SALE' ELSE status END");

        Method consume = ItemMapper.class.getMethod("consumeLockedStockOnComplete", Long.class, int.class);
        String consumeSql = String.join(" ", consume.getAnnotation(Update.class).value());
        assertThat(consumeSql)
                .contains("locked_stock = locked_stock - #{quantity}")
                .contains("SOLD");

        Method credit = UserMapper.class.getMethod("adjustCreditScore", Long.class, int.class);
        String creditSql = String.join(" ", credit.getAnnotation(Update.class).value());
        assertThat(creditSql).contains("LEAST(150, GREATEST(0, credit_score + #{delta}))");
    }

    @Test
    void orderPropertiesProvideSpecDefaultsAndDelayLuaExists() {
        OrderProperties props = new OrderProperties();
        assertThat(props.getConfirmTimeout()).isEqualTo(Duration.ofHours(24));
        assertThat(props.getMeetupTimeout()).isEqualTo(Duration.ofDays(7));
        assertThat(new ClassPathResource("lua/pop_due_delay_events.lua").exists()).isTrue();
    }
}
