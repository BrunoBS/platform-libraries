package br.com.portalmanager.platform.library.messaging.internal.cache;

import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertTrue;

class NoOpApiMessageCacheTest {

    private final NoOpApiMessageCache cache = new NoOpApiMessageCache();

    @Test
    void shouldAlwaysMiss() {
        // Garante que qualquer busca por chave e locale sempre retornará um Optional vazio
        assertTrue(cache.get("user.not.found", Locale.US).isEmpty());
        assertTrue(cache.get("order.expired", Locale.forLanguageTag("pt-BR")).isEmpty());
    }
}
