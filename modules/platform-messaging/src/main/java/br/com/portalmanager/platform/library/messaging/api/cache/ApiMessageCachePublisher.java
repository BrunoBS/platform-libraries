package br.com.portalmanager.platform.library.messaging.api.cache;

import br.com.portalmanager.platform.library.messaging.api.model.ApiMessage;

import java.util.Collection;
import java.util.Map;

/** Writes runtime message definitions to the Platform Messaging cache. */
public interface ApiMessageCachePublisher {

    /** Replaces every cached locale for one positive source identifier. */
    void replaceSource(long sourceId, Collection<ApiMessage> messages);

    /** Replaces the complete catalog after the caller has read its source successfully. */
    void replaceAll(Map<Long, ? extends Collection<ApiMessage>> catalog);
}
