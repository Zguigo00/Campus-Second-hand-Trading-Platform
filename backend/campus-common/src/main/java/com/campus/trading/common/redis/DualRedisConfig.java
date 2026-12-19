package com.campus.trading.common.redis;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.connection.RedisPassword;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceClientConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Duration;

@Configuration
@EnableConfigurationProperties(DualRedisProperties.class)
public class DualRedisConfig {

    @Bean(name = "cacheRedisConnectionFactory")
    public LettuceConnectionFactory cacheRedisConnectionFactory(DualRedisProperties properties) {
        return buildFactory(properties.getCache());
    }

    @Bean(name = "stateRedisConnectionFactory")
    public LettuceConnectionFactory stateRedisConnectionFactory(DualRedisProperties properties) {
        return buildFactory(properties.getState());
    }

    @Bean(name = "cacheRedisTemplate")
    public StringRedisTemplate cacheRedisTemplate(
            @Qualifier("cacheRedisConnectionFactory") LettuceConnectionFactory factory
    ) {
        return new StringRedisTemplate(factory);
    }

    @Bean(name = "stateRedisTemplate")
    public StringRedisTemplate stateRedisTemplate(
            @Qualifier("stateRedisConnectionFactory") LettuceConnectionFactory factory
    ) {
        return new StringRedisTemplate(factory);
    }

    private LettuceConnectionFactory buildFactory(DualRedisProperties.Endpoint endpoint) {
        RedisStandaloneConfiguration standalone = new RedisStandaloneConfiguration(endpoint.getHost(), endpoint.getPort());
        standalone.setDatabase(endpoint.getDatabase());
        if (endpoint.getPassword() != null && !endpoint.getPassword().isBlank()) {
            standalone.setPassword(RedisPassword.of(endpoint.getPassword()));
        }
        LettuceClientConfiguration clientConfig = LettuceClientConfiguration.builder()
                .commandTimeout(Duration.ofMillis(endpoint.getTimeoutMs()))
                .build();
        return new LettuceConnectionFactory(standalone, clientConfig);
    }
}
