package br.com.portalmanager.platform.library.messaging.internal.cache;

import br.com.portalmanager.platform.library.messaging.api.cache.ApiMessageCachePublisher;
import br.com.portalmanager.platform.library.messaging.api.model.ApiMessage;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class NoOpApiMessageCachePublisher implements ApiMessageCachePublisher {

    private static final Logger log = LoggerFactory.getLogger(NoOpApiMessageCachePublisher.class);
    private static final AtomicBoolean WARNING_LOGGED = new AtomicBoolean();

    @Override
    public void replaceSource(long sourceId, Collection<ApiMessage> messages) {
        requireSourceId(sourceId);
        Objects.requireNonNull(messages, "messages must not be null");
        warnUnavailable();
    }

    @Override
    public void replaceAll(Map<Long, ? extends Collection<ApiMessage>> catalog) {
        Objects.requireNonNull(catalog, "catalog must not be null");
        catalog.forEach((sourceId, messages) -> {
            if (sourceId == null) {
                throw new IllegalArgumentException("sourceId must not be null");
            }
            requireSourceId(sourceId);
            Objects.requireNonNull(messages, "messages must not be null");
        });
        warnUnavailable();
    }

    private void requireSourceId(long sourceId) {
        if (sourceId <= 0) {
            throw new IllegalArgumentException("sourceId must be positive");
        }
    }

    private void warnUnavailable() {
        if (WARNING_LOGGED.compareAndSet(false, true)) {
            log.error("Platform messaging cache publisher is unavailable; Redis catalog synchronization is disabled");
        }
    }
}
