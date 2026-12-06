package br.com.portalmanager.platform.library.messaging.internal.cache;

import br.com.portalmanager.platform.library.messaging.api.model.ApiMessage;
import br.com.portalmanager.platform.library.redis.api.store.RedisStore;

import java.util.Locale;
import java.util.Optional;

public class RedisApiMessageCache implements ApiMessageCache {

    private static final String CACHE_PREFIX = "platform:message:";

    private final RedisStore redisStore;
    public RedisApiMessageCache(RedisStore redisStore) {
        this.redisStore = redisStore;
    }

    private String key(String k, Locale l) {
        return CACHE_PREFIX + k + ":" + l.toLanguageTag();
    }

    @Override
    public Optional<ApiMessage> get(String k, Locale l) {
        try {
            return redisStore.get(key(k, l), ApiMessage.class);
        } catch (RuntimeException exception) {
            return Optional.empty();
        }
    }

}
