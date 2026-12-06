package br.com.portalmanager.platform.library.audit.internal.outbox;

import br.com.portalmanager.platform.library.audit.api.contract.outbox.AuditOutboxEntity;
import br.com.portalmanager.platform.library.audit.api.contract.outbox.AuditOutboxRepository;
import br.com.portalmanager.platform.library.audit.api.annotation.Auditable;
import br.com.portalmanager.platform.library.audit.internal.context.AuditAuthorizationContextResolver;
import br.com.portalmanager.platform.library.audit.api.contract.model.AuditAction;
import br.com.portalmanager.platform.library.audit.api.contract.model.AuditContext;
import br.com.portalmanager.platform.library.testing.database.api.annotation.WithMySql;
import br.com.portalmanager.platform.library.objectstorage.api.contract.ObjectStorageClient;
import br.com.portalmanager.platform.library.scheduling.api.contract.task.PlatformTaskScheduler;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

import java.util.Map;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@WithMySql
@SpringBootTest(
        classes = AuditOutboxTransactionIT.TestApplication.class,
        properties = {
                "spring.application.name=platform-audit-transaction-test",
                "platform.audit.enabled=true",
                "platform.audit.service-name=transaction-test",
                "platform.audit.outbox.destination=audit",
                "platform.audit.audit-service.base-url=http://localhost:8080",
                "platform.object-storage.provider=AWS",
                "platform.object-storage.region=us-east-1",
                "platform.object-storage.destinations.audit.bucket=audit-test",
                "golden.scheduling.distributed-lock.enabled=false",
                "spring.jpa.hibernate.ddl-auto=none",
                "spring.jpa.properties.hibernate.type.json_format_mapper=jackson3",
                "spring.flyway.enabled=false"
        }
)
class AuditOutboxTransactionIT {

    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired ObjectMapper objectMapper;
    @Autowired AuditedUseCase useCase;

    @BeforeEach
    void prepareTables() {
        if (!outboxTableExists()) {
            new ResourceDatabasePopulator(new ClassPathResource(
                    "platform-audit/db/mysql/create-audit-outbox.sql"
            )).execute(Objects.requireNonNull(jdbcTemplate.getDataSource()));
        }
        jdbcTemplate.execute("CREATE TABLE IF NOT EXISTS DOMAIN_CHANGE (IDENTIFIER VARCHAR(36) PRIMARY KEY)");
        jdbcTemplate.update("DELETE FROM DOMAIN_CHANGE");
        jdbcTemplate.update("DELETE FROM audit_outbox");
    }

    @Test
    void shouldCommitDomainAndOutboxRowsTogether() {
        useCase.execute(false);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM DOMAIN_CHANGE", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_outbox", Integer.class)).isEqualTo(1);
        String payload = jdbcTemplate.queryForObject("SELECT payload FROM audit_outbox", String.class);
        JsonNode payloadNode = objectMapper.readTree(payload);
        assertThat(payloadNode.path("identifier").asText()).isEqualTo("resource-1");
    }

    @Test
    void shouldRollbackDomainChangeWhenUseCaseFailsBeforeOutboxCapture() {
        assertThatThrownBy(() -> useCase.execute(true)).isInstanceOf(IllegalStateException.class);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM DOMAIN_CHANGE", Integer.class)).isZero();
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_outbox", Integer.class)).isZero();
    }

    @Test
    void shouldRollbackDomainChangeWhenOutboxInsertFails() {
        jdbcTemplate.execute("ALTER TABLE audit_outbox ADD CONSTRAINT CK_audit_outbox_TEST CHECK (status <> 'PENDING')");

        try {
            assertThatThrownBy(() -> useCase.execute(false)).isInstanceOf(RuntimeException.class);

            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM DOMAIN_CHANGE", Integer.class)).isZero();
            assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_outbox", Integer.class)).isZero();
        } finally {
            jdbcTemplate.execute("ALTER TABLE audit_outbox DROP CHECK CK_audit_outbox_TEST");
        }
    }

    @Test
    void shouldRollbackPurgeWhenTheRemovedObjectIsNotReturned() {
        jdbcTemplate.update("INSERT INTO DOMAIN_CHANGE (IDENTIFIER) VALUES (?)", "resource-1");

        assertThatThrownBy(() -> useCase.purgeWithoutSnapshot("resource-1"))
                .isInstanceOf(br.com.portalmanager.platform.library.messaging.api.exception.ValidationException.class);

        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM DOMAIN_CHANGE", Integer.class)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject("SELECT COUNT(*) FROM audit_outbox", Integer.class)).isZero();
    }

    private boolean outboxTableExists() {
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*)
                  FROM INFORMATION_SCHEMA.TABLES
                 WHERE TABLE_SCHEMA = DATABASE()
                   AND LOWER(TABLE_NAME) = 'audit_outbox'
                """, Integer.class);
        return count != null && count > 0;
    }

    @Entity
    @Table(name = "audit_outbox", uniqueConstraints = @UniqueConstraint(
            name = "UK_audit_outbox_IDENTIFIER", columnNames = "identifier"))
    public static class TestAuditOutboxEntity extends AuditOutboxEntity {
        protected TestAuditOutboxEntity() {
        }
    }

    public interface TestAuditOutboxRepository extends AuditOutboxRepository<TestAuditOutboxEntity> {
    }

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = AuditOutboxTransactionIT.class)
    @EnableJpaRepositories(basePackageClasses = AuditOutboxTransactionIT.class, considerNestedRepositories = true)
    @Import(TestBeans.class)
    static class TestApplication {
    }

    @Configuration(proxyBeanMethods = false)
    static class TestBeans {
        @Bean
        AuditAuthorizationContextResolver auditAuthorizationContextResolver() {
            AuditAuthorizationContextResolver resolver = mock(AuditAuthorizationContextResolver.class);
            when(resolver.resolve()).thenReturn(
                    new AuditContext("account-1", "application-1", "DEV", "user-1", "correlation-1"));
            return resolver;
        }

        @Bean
        ObjectStorageClient objectStorageClient() {
            return mock(ObjectStorageClient.class);
        }

        @Bean
        S3Client testS3Client() {
            return mock(S3Client.class);
        }

        @Bean
        S3Presigner testS3Presigner() {
            return mock(S3Presigner.class);
        }

        @Bean(initMethod = "initialize", destroyMethod = "shutdown")
        ThreadPoolTaskScheduler testTaskScheduler() {
            ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
            scheduler.setPoolSize(1);
            scheduler.setThreadNamePrefix("audit-test-scheduler-");
            return scheduler;
        }

        @Bean
        PlatformTaskScheduler platformTaskScheduler(TaskScheduler testTaskScheduler) {
            return new PlatformTaskScheduler(() -> testTaskScheduler);
        }

        @Bean
        AuditedUseCase auditedUseCase(JdbcTemplate jdbcTemplate) {
            return new AuditedUseCase(jdbcTemplate);
        }
    }

    static class AuditedUseCase {
        private final JdbcTemplate jdbcTemplate;

        AuditedUseCase(JdbcTemplate jdbcTemplate) {
            this.jdbcTemplate = jdbcTemplate;
        }

        @Transactional
        @Auditable(action = AuditAction.CREATE, event = "CREATED", resourceType = "KEY")
        public Map<String, String> execute(boolean failAfterWrite) {
            jdbcTemplate.update("INSERT INTO DOMAIN_CHANGE (IDENTIFIER) VALUES (?)", "resource-1");
            if (failAfterWrite) {
                throw new IllegalStateException("business failure");
            }
            return Map.of("identifier", "resource-1", "name", "timeout");
        }

        @Transactional
        @Auditable(action = AuditAction.PURGE, event = "PURGED", resourceType = "KEY")
        public Map<String, String> purgeWithoutSnapshot(String identifier) {
            jdbcTemplate.update("DELETE FROM DOMAIN_CHANGE WHERE IDENTIFIER = ?", identifier);
            return null;
        }

    }
}
