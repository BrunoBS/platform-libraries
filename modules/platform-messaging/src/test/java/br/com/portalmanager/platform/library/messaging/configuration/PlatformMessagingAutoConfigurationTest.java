package br.com.portalmanager.platform.library.messaging.configuration;

import br.com.portalmanager.platform.library.messaging.api.exception.PlatformConfigurationException;
import br.com.portalmanager.platform.library.messaging.api.repository.ApiMessageRepository;
import br.com.portalmanager.platform.library.messaging.internal.repository.NoOpApiMessageRepository;
import br.com.portalmanager.platform.library.messaging.api.resolver.ApiMessageResolver;
import br.com.portalmanager.platform.library.messaging.internal.web.ApiExceptionHandler;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

class PlatformMessagingAutoConfigurationTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(PlatformMessagingAutoConfiguration.class, PlatformMessagingRedisAutoConfiguration.class));


    @Test
    void shouldNotLoadBeansWhenDisabled() {
        this.contextRunner
                .withPropertyValues("platform.messaging.enabled=false")
                .run(context -> {
                    assertThat(context).doesNotHaveBean(ApiMessageResolver.class);
                    assertThat(context).doesNotHaveBean(ApiExceptionHandler.class);
                    assertThat(context).doesNotHaveBean(ApiMessageRepository.class);
                });
    }

    @Test
    void shouldUseNoOpRepositoryByDefault() {
        this.contextRunner
                .withPropertyValues(
                        "platform.messaging.enabled=true",
                        "platform.messaging.default-locale=pt-BR",
                        "spring.application.name=test-service"
                )
                .run(context -> {
                    assertThat(context).hasSingleBean(ApiMessageRepository.class);
                    assertThat(context.getBean(ApiMessageRepository.class))
                            .isInstanceOf(NoOpApiMessageRepository.class);
                    assertThat(context).hasSingleBean(ApiMessageResolver.class);
                    assertThat(context).hasSingleBean(ApiExceptionHandler.class);
                });
    }

    @Test
    void shouldFailStartupWhenApplicationNameIsMissing() {
        this.contextRunner
                .withPropertyValues(
                        "platform.messaging.enabled=true",
                        "platform.messaging.default-locale=pt-BR"
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(PlatformConfigurationException.class)
                            .hasRootCauseMessage(
                                    "spring.application.name is required when platform.messaging is enabled"
                            );

                    PlatformConfigurationException exception =
                            (PlatformConfigurationException) context.getStartupFailure().getCause().getCause();

                    assertThat(exception.getErrorResponse().code()).isEqualTo("PLT-MSG-001");
                    assertThat(exception.getErrorResponse().message())
                            .isEqualTo("spring.application.name is required when platform.messaging is enabled");
                    assertThat(exception.getErrorResponse().solution())
                            .isEqualTo("Configure spring.application.name with the service name.");
                    assertThat(exception.getErrorResponse().details()).isEmpty();
                    assertThat(exception.getErrorResponse().path()).isNull();
                    assertThat(exception.getErrorResponse().correlationId()).isNull();
                });
    }

    @Test
    void shouldFailStartupWhenApplicationNameIsBlank() {
        this.contextRunner
                .withPropertyValues(
                        "platform.messaging.enabled=true",
                        "platform.messaging.default-locale=pt-BR",
                        "spring.application.name=   "
                )
                .run(context -> {
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .hasRootCauseInstanceOf(PlatformConfigurationException.class)
                            .hasRootCauseMessage(
                                    "spring.application.name is required when platform.messaging is enabled"
                            );

                    PlatformConfigurationException exception =
                            (PlatformConfigurationException) context.getStartupFailure().getCause().getCause();

                    assertThat(exception.getErrorResponse().code()).isEqualTo("PLT-MSG-001");
                    assertThat(exception.getErrorResponse().message())
                            .isEqualTo("spring.application.name is required when platform.messaging is enabled");
                    assertThat(exception.getErrorResponse().solution())
                            .isEqualTo("Configure spring.application.name with the service name.");
                    assertThat(exception.getErrorResponse().details()).isEmpty();
                    assertThat(exception.getErrorResponse().path()).isNull();
                    assertThat(exception.getErrorResponse().correlationId()).isNull();
                });
    }
}
