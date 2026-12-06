package br.com.portalmanager.platform.library.messaging.configuration;

import br.com.portalmanager.platform.library.messaging.internal.cache.ApiMessageCache;
import br.com.portalmanager.platform.library.messaging.internal.cache.RedisApiMessageCache;
import br.com.portalmanager.platform.library.messaging.api.cache.ApiMessageCachePublisher;
import br.com.portalmanager.platform.library.messaging.api.configuration.PlatformMessagingProperties;
import br.com.portalmanager.platform.library.messaging.internal.cache.RedisApiMessageCachePublisher;
import br.com.portalmanager.platform.library.redis.api.store.RedisStore;
import br.com.portalmanager.platform.library.redis.configuration.PlatformRedisAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;

@AutoConfiguration(
        after = PlatformRedisAutoConfiguration.class,
        before = PlatformMessagingAutoConfiguration.class
)
@ConditionalOnBean(RedisStore.class)
@ConditionalOnProperty(
        prefix = "platform.messaging",
        name = "enabled",
        havingValue = "true",
        matchIfMissing = true
)
public class PlatformMessagingRedisAutoConfiguration {

    @Bean
    @ConditionalOnProperty(prefix = "platform.messaging.cache", name = "enabled", havingValue = "true")
    @ConditionalOnMissingBean(ApiMessageCache.class)
    ApiMessageCache redisApiMessageCache(
            PlatformMessagingProperties properties,
            RedisStore redisStore
    ) {
        return new RedisApiMessageCache(sharedStore(properties, redisStore), properties.getCache().getTtl());
    }

    @Bean
    @ConditionalOnMissingBean(ApiMessageCachePublisher.class)
    ApiMessageCachePublisher redisApiMessageCachePublisher(PlatformMessagingProperties properties, RedisStore redisStore) {
        return new RedisApiMessageCachePublisher(sharedStore(properties, redisStore));
    }

    private RedisStore sharedStore(PlatformMessagingProperties properties, RedisStore redisStore) {
        String namespace = properties.getCache().getNamespace();
        if (namespace == null || namespace.isBlank()) {
            namespace = PlatformMessagingProperties.DEFAULT_CACHE_NAMESPACE;
        }
        return redisStore.withNamespace(namespace.trim());
    }
}
