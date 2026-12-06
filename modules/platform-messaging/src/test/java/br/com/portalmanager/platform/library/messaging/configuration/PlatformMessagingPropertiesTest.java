package br.com.portalmanager.platform.library.messaging.configuration;

import br.com.portalmanager.platform.library.messaging.api.configuration.PlatformMessagingProperties;
import org.junit.jupiter.api.Test;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlatformMessagingPropertiesTest {

    @Test
    void shouldInitializeWithDefaultValues() {
        PlatformMessagingProperties properties = new PlatformMessagingProperties();

        assertTrue(properties.isEnabled());
        assertEquals("pt-BR", properties.getDefaultLocale());
        assertFalse(properties.getCache().isEnabled());
        assertEquals("platform-messaging", properties.getCache().getNamespace());
        assertEquals(Locale.forLanguageTag("pt-BR"), properties.resolveDefaultLocale());
    }

    @Test
    void shouldFallbackToSafeLocaleWhenConfiguredLocaleIsInvalid() {
        PlatformMessagingProperties properties = new PlatformMessagingProperties();

        properties.setDefaultLocale("   ");

        assertEquals(Locale.forLanguageTag("pt-BR"), properties.resolveDefaultLocale());
    }

    @Test
    void shouldResolveConfiguredLocale() {
        PlatformMessagingProperties properties = new PlatformMessagingProperties();

        properties.setDefaultLocale("en-US");

        assertEquals(Locale.forLanguageTag("en-US"), properties.resolveDefaultLocale());
    }
}
