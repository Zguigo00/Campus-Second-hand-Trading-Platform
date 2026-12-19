package com.campus.trading.domain.item;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class ItemDomainConfig {

    @Bean
    @ConditionalOnMissingBean(ItemCacheEvictor.class)
    public ItemCacheEvictor defaultItemCacheEvictor() {
        return itemId -> { };
    }
}
