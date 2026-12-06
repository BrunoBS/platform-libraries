package br.com.portalmanager.platform.library.messaging.internal.cache;

import br.com.portalmanager.platform.library.messaging.api.model.ApiMessage;

import java.util.Locale;
import java.util.Optional;

public final class NoOpApiMessageCache implements ApiMessageCache {

    @Override
    public Optional<ApiMessage> get(String messageKey, Locale locale) {
        return Optional.empty();
    }

}
