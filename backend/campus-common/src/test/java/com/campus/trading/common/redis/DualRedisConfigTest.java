package com.campus.trading.common.redis;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import static org.assertj.core.api.Assertions.assertThat;

class DualRedisConfigTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(DualRedisConfig.class)
            .withPropertyValues(
                    "app.redis.cache.host=cache-host",
                    "app.redis.cache.port=6379",
                    "app.redis.cache.database=0",
                    "app.redis.state.host=state-host",
                    "app.redis.state.port=6380",
                    "app.redis.state.database=0"
            );

    @Test
    void createsIsolatedCacheAndStateRedisTemplatesWithDistinctEndpoints() {
        contextRunner.run(context -> {
            assertThat(context).hasBean("cacheRedisTemplate");
            assertThat(context).hasBean("stateRedisTemplate");

            StringRedisTemplate cacheTemplate = context.getBean("cacheRedisTemplate", StringRedisTemplate.class);
            StringRedisTemplate stateTemplate = context.getBean("stateRedisTemplate", StringRedisTemplate.class);

            assertThat(cacheTemplate.getConnectionFactory()).isNotSameAs(stateTemplate.getConnectionFactory());

            LettuceConnectionFactory cacheFactory = (LettuceConnectionFactory) cacheTemplate.getConnectionFactory();
            LettuceConnectionFactory stateFactory = (LettuceConnectionFactory) stateTemplate.getConnectionFactory();

            assertThat(cacheFactory.getHostName()).isEqualTo("cache-host");
            assertThat(cacheFactory.getPort()).isEqualTo(6379);
            assertThat(stateFactory.getHostName()).isEqualTo("state-host");
            assertThat(stateFactory.getPort()).isEqualTo(6380);
        });
    }
}
