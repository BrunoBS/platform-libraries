package br.com.portalmanager.platform.library.messaging.api.configuration;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Locale;

@ConfigurationProperties(prefix = "platform.messaging")
public class PlatformMessagingProperties {

    public static final String DEFAULT_LOCALE = "pt-BR";
    public static final String DEFAULT_CACHE_NAMESPACE = "platform-messaging";

    private boolean enabled = true;
    private String defaultLocale = DEFAULT_LOCALE;
    private final Cache cache = new Cache();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public String getDefaultLocale() {
        return defaultLocale;
    }

    public void setDefaultLocale(String defaultLocale) {
        this.defaultLocale = defaultLocale;
    }

    public Locale resolveDefaultLocale() {
        if (defaultLocale == null || defaultLocale.isBlank()) {
            return Locale.forLanguageTag(DEFAULT_LOCALE);
        }

        Locale locale = Locale.forLanguageTag(defaultLocale.trim());
        return Locale.ROOT.equals(locale)
                ? Locale.forLanguageTag(DEFAULT_LOCALE)
                : locale;
    }

    public Cache getCache() {
        return cache;
    }

    public static class Cache {
        private boolean enabled;
        private String namespace = DEFAULT_CACHE_NAMESPACE;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getNamespace() {
            return namespace;
        }

        public void setNamespace(String namespace) {
            this.namespace = namespace;
        }
    }
}
