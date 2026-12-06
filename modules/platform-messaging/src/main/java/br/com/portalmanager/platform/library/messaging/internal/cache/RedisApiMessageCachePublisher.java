package br.com.portalmanager.platform.library.messaging.internal.cache;

import br.com.portalmanager.platform.library.messaging.api.cache.ApiMessageCachePublisher;
import br.com.portalmanager.platform.library.messaging.api.model.ApiMessage;
import br.com.portalmanager.platform.library.redis.api.store.RedisKeyPage;
import br.com.portalmanager.platform.library.redis.api.store.RedisStore;
import tools.jackson.core.type.TypeReference;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class RedisApiMessageCachePublisher implements ApiMessageCachePublisher {

    private static final String CACHE_PREFIX = "platform:message:";
    private static final String SOURCE_INDEX_PREFIX = CACHE_PREFIX + "source-index:";
    private static final int SCAN_COUNT = 500;

    private final RedisStore redisStore;

    public RedisApiMessageCachePublisher(RedisStore redisStore) {
        this.redisStore = Objects.requireNonNull(redisStore);
    }

    @Override
    public void replaceSource(long sourceId, Collection<ApiMessage> messages) {
        requireSourceId(sourceId);
        List<ApiMessage> snapshot = requireMessages(messages);
        String indexKey = sourceIndexKey(sourceId);
        List<String> previousKeys = redisStore.get(indexKey, new TypeReference<List<String>>() {})
                .orElseGet(List::of);
        if (!previousKeys.isEmpty()) {
            redisStore.deleteAll(previousKeys);
        }

        List<String> currentKeys = new ArrayList<>(snapshot.size());
        for (ApiMessage message : snapshot) {
            String key = messageKey(message);
            redisStore.set(key, message);
            currentKeys.add(key);
        }
        if (currentKeys.isEmpty()) {
            redisStore.delete(indexKey);
        } else {
            redisStore.set(indexKey, currentKeys);
        }
    }

    @Override
    public void replaceAll(Map<Long, ? extends Collection<ApiMessage>> catalog) {
        Objects.requireNonNull(catalog, "catalog must not be null");
        Map<Long, List<ApiMessage>> snapshot = new LinkedHashMap<>();
        catalog.forEach((sourceId, messages) -> {
            if (sourceId == null) {
                throw new IllegalArgumentException("sourceId must not be null");
            }
            requireSourceId(sourceId);
            snapshot.put(sourceId, requireMessages(messages));
        });

        // Do not clear Redis until the caller has built and supplied the complete snapshot.
        List<String> previousKeys = scanKeys(CACHE_PREFIX);
        if (!previousKeys.isEmpty()) {
            redisStore.deleteAll(previousKeys);
        }
        snapshot.forEach(this::writeSource);
    }

    private void writeSource(long sourceId, Collection<ApiMessage> messages) {
        List<String> currentKeys = new ArrayList<>(messages.size());
        for (ApiMessage message : messages) {
            String key = messageKey(message);
            redisStore.set(key, message);
            currentKeys.add(key);
        }
        if (!currentKeys.isEmpty()) {
            redisStore.set(sourceIndexKey(sourceId), currentKeys);
        }
    }

    private List<String> scanKeys(String prefix) {
        List<String> keys = new ArrayList<>();
        String cursor = "0";
        do {
            RedisKeyPage page = redisStore.scan(prefix, cursor, SCAN_COUNT);
            keys.addAll(page.keys());
            cursor = page.cursor();
        } while (!"0".equals(cursor));
        return keys;
    }

    private String messageKey(ApiMessage message) {
        return CACHE_PREFIX + message.messageKey() + ":" + message.locale();
    }

    private String sourceIndexKey(long sourceId) {
        return SOURCE_INDEX_PREFIX + sourceId;
    }

    private void requireSourceId(long sourceId) {
        if (sourceId <= 0) {
            throw new IllegalArgumentException("sourceId must be positive");
        }
    }

    private List<ApiMessage> requireMessages(Collection<ApiMessage> messages) {
        Objects.requireNonNull(messages, "messages must not be null");
        return messages.stream().map(message -> Objects.requireNonNull(message, "message must not be null")).toList();
    }
}
