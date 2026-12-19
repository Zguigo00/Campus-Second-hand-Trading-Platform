package com.campus.trading.api.config;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.campus.trading.api.CampusTradingApplication;
import com.campus.trading.common.redis.DualRedisConfig;
import com.campus.trading.domain.config.MybatisPlusConfig;
import org.junit.jupiter.api.Test;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.actuate.autoconfigure.data.redis.RedisHealthContributorAutoConfiguration;
import org.springframework.boot.actuate.autoconfigure.data.redis.RedisReactiveHealthContributorAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.data.redis.RedisAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisReactiveAutoConfiguration;
import org.springframework.boot.autoconfigure.data.redis.RedisRepositoriesAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CampusTradingApplicationBootstrapTest {

    @Test
    void excludesSingleRedisAndDefaultUserDetailsAutoConfigurations() {
        SpringBootApplication annotation = CampusTradingApplication.class.getAnnotation(SpringBootApplication.class);
        assertThat(annotation).isNotNull();
        List<Class<?>> excluded = Arrays.asList(annotation.exclude());

        assertThat(excluded).contains(
                RedisAutoConfiguration.class,
                RedisReactiveAutoConfiguration.class,
                RedisRepositoriesAutoConfiguration.class,
                UserDetailsServiceAutoConfiguration.class
        );
    }

    @Test
    void dualRedisContextBootsCleanlyWithRedisHealthContributors() {
        new ApplicationContextRunner()
                .withUserConfiguration(DualRedisConfig.class)
                .withConfiguration(AutoConfigurations.of(
                        RedisHealthContributorAutoConfiguration.class,
                        RedisReactiveHealthContributorAutoConfiguration.class
                ))
                .withPropertyValues(
                        "app.redis.cache.host=localhost",
                        "app.redis.cache.port=6379",
                        "app.redis.state.host=localhost",
                        "app.redis.state.port=6380"
                )
                .run(context -> {
                    assertThat(context).hasNotFailed();
                    assertThat(context).hasBean("cacheRedisTemplate");
                    assertThat(context).hasBean("stateRedisTemplate");
                });
    }

    @Test
    void mapperScanRestrictsToBaseMapperSoServiceInterfacesAreNotHijacked() {
        MapperScan mapperScan = MybatisPlusConfig.class.getAnnotation(MapperScan.class);
        assertThat(mapperScan).isNotNull();
        assertThat(mapperScan.markerInterface()).isEqualTo(BaseMapper.class);
    }
}
