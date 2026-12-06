package br.com.portalmanager.platform.library.audit.internal.outbox;

import br.com.portalmanager.platform.library.audit.api.configuration.PlatformAuditProperties;
import br.com.portalmanager.platform.library.audit.api.contract.model.AuditOutboxStatus;
import br.com.portalmanager.platform.library.audit.api.contract.outbox.AuditOutboxEntity;
import br.com.portalmanager.platform.library.audit.api.contract.outbox.AuditOutboxRepository;
import br.com.portalmanager.platform.library.objectstorage.api.contract.ObjectStorageClient;
import br.com.portalmanager.platform.library.objectstorage.api.contract.model.ObjectHeaders;
import br.com.portalmanager.platform.library.objectstorage.api.contract.model.ObjectReference;
import br.com.portalmanager.platform.library.objectstorage.api.contract.model.WriteMode;
import br.com.portalmanager.platform.library.objectstorage.api.contract.request.UploadRequest;
import br.com.portalmanager.platform.library.objectstorage.api.contract.response.UploadResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.core.json.JsonWriteFeature;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/** Uploads committed events and keeps their outbox row until the Audit Service confirms persistence. */
public final class AuditOutboxProcessor {
    private static final Logger LOGGER = LoggerFactory.getLogger(AuditOutboxProcessor.class);
    private static final List<AuditOutboxStatus> RETRY_STATUSES =
            List.of(AuditOutboxStatus.PENDING, AuditOutboxStatus.RETRY, AuditOutboxStatus.WAITING_AUDIT);
    private static final List<AuditOutboxStatus> RECOVERABLE_STATUSES =
            List.of(AuditOutboxStatus.PENDING, AuditOutboxStatus.RETRY, AuditOutboxStatus.WAITING_AUDIT,
                    AuditOutboxStatus.PROCESSING);

    private final AuditOutboxRepository<?> repository;
    private final ObjectStorageClient objectStorageClient;
    private final AuditServiceClient auditServiceClient;
    private final PlatformAuditProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transaction;

    public AuditOutboxProcessor(
            AuditOutboxRepository<?> repository,
            ObjectStorageClient objectStorageClient,
            AuditServiceClient auditServiceClient,
            PlatformAuditProperties properties,
            ObjectMapper objectMapper,
            PlatformTransactionManager transactionManager) {
        this.repository = repository;
        this.objectStorageClient = objectStorageClient;
        this.auditServiceClient = auditServiceClient;
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** Starts the first upload after the transaction that inserted the outbox row commits. */
    public void processNew(String identifier) {
        process(identifier, List.of(AuditOutboxStatus.PENDING));
    }

    /** Runs the ten-minute cycle: initial uploads and the first three unsuccessful attempts. */
    public void processShortRetryBatch() {
        try {
            Instant now = Instant.now();
            Pageable page = firstPage();
            List<String> identifiers = new ArrayList<>(repository
                    .findByStatusInAndAttemptsLessThanAndNextAttemptAtLessThanEqualOrderByCreatedAtAscIdAsc(
                            RETRY_STATUSES, properties.getOutbox().getInitialAttempts(), now, page)
                    .stream().map(AuditOutboxEntity::getIdentifier).toList());
            int remaining = properties.getOutbox().getBatchSize() - identifiers.size();
            if (remaining > 0) {
                identifiers.addAll(repository.findByStatusAndCreatedAtLessThanEqualAndNextAttemptAtIsNullOrderByCreatedAtAscIdAsc(
                        AuditOutboxStatus.PENDING, now.minus(properties.getOutbox().getShortRetryDelay()), page(remaining))
                        .stream().map(AuditOutboxEntity::getIdentifier).toList());
            }
            remaining = properties.getOutbox().getBatchSize() - identifiers.size();
            if (remaining > 0) {
                identifiers.addAll(repository.findByStatusAndAttemptsLessThanAndClaimedAtLessThanEqualOrderByCreatedAtAscIdAsc(
                        AuditOutboxStatus.PROCESSING, properties.getOutbox().getInitialAttempts(),
                        now.minus(properties.getOutbox().getProcessingLease()), page(remaining))
                        .stream().map(AuditOutboxEntity::getIdentifier).toList());
            }
            processBatch(identifiers, RECOVERABLE_STATUSES);
        } catch (RuntimeException failure) {
            LOGGER.error("Audit outbox short-retry batch failed", failure);
        }
    }

    /** Runs the daily cycle and removes ERROR rows after their ten-day retention period. */
    public void processDailyRetryBatch() {
        try {
            Instant now = Instant.now();
            Pageable page = firstPage();
            List<String> identifiers = new ArrayList<>(repository
                    .findByStatusInAndAttemptsGreaterThanEqualAndNextAttemptAtLessThanEqualOrderByCreatedAtAscIdAsc(
                            RETRY_STATUSES, properties.getOutbox().getInitialAttempts(), now, page)
                    .stream().map(AuditOutboxEntity::getIdentifier).toList());
            int remaining = properties.getOutbox().getBatchSize() - identifiers.size();
            if (remaining > 0) {
                identifiers.addAll(repository.findByStatusInAndNextAttemptAtLessThanEqualOrderByCreatedAtAscIdAsc(
                        List.of(AuditOutboxStatus.ERROR), now, page(remaining)).stream()
                        .map(AuditOutboxEntity::getIdentifier).toList());
            }
            remaining = properties.getOutbox().getBatchSize() - identifiers.size();
            if (remaining > 0) {
                identifiers.addAll(repository.findByStatusAndAttemptsGreaterThanEqualAndClaimedAtLessThanEqualOrderByCreatedAtAscIdAsc(
                        AuditOutboxStatus.PROCESSING, properties.getOutbox().getInitialAttempts(),
                        now.minus(properties.getOutbox().getProcessingLease()), page(remaining))
                        .stream().map(AuditOutboxEntity::getIdentifier).toList());
            }
            processBatch(identifiers, List.of(
                    AuditOutboxStatus.PENDING, AuditOutboxStatus.RETRY, AuditOutboxStatus.WAITING_AUDIT,
                    AuditOutboxStatus.PROCESSING, AuditOutboxStatus.ERROR));
        } catch (RuntimeException failure) {
            LOGGER.error("Audit outbox daily-retry batch failed", failure);
        }
    }

    public void processFastBatch() { processShortRetryBatch(); }
    public void processDailyBatch() { processDailyRetryBatch(); }

    private void processBatch(List<String> identifiers, List<AuditOutboxStatus> eligibleStatuses) {
        for (String identifier : identifiers) process(identifier, eligibleStatuses);
    }

    private void process(String identifier, List<AuditOutboxStatus> eligibleStatuses) {
        try {
            Instant now = Instant.now();
            Duration lease = properties.getOutbox().getProcessingLease();
            ClaimResult claim = transaction.execute(status -> {
                AuditOutboxEntity beforeClaim = repository.findByIdentifier(identifier).orElse(null);
                if (beforeClaim == null) return null;
                int updated = repository.claim(identifier, eligibleStatuses, AuditOutboxStatus.PROCESSING,
                        now, now.minus(lease));
                AuditOutboxEntity claimed = updated == 1 ? repository.findByIdentifier(identifier).orElse(null) : null;
                return claimed == null ? null : new ClaimResult(claimed, beforeClaim.getStatus(), beforeClaim.getAttempts());
            });
            if (claim == null) return;

            AuditOutboxEntity entry = claim.entry();
            if (claim.previousStatus() == AuditOutboxStatus.ERROR) {
                boolean legacyDailyRetry = claim.attempts() < properties.getOutbox().getMaximumAttempts()
                        && now.isBefore(entry.getCreatedAt().plus(Duration.ofDays(
                                properties.getOutbox().getMaximumRecoveryDays())));
                if (legacyDailyRetry) {
                    uploadAndWait(entry);
                } else {
                    remove(entry.getIdentifier());
                    LOGGER.error("Audit outbox error row expired and was removed: eventId={}, attempts={}",
                            entry.getIdentifier(), entry.getAttempts());
                }
                return;
            }
            if (claim.attempts() >= properties.getOutbox().getMaximumAttempts()
                    || !now.isBefore(entry.getCreatedAt().plus(Duration.ofDays(
                            properties.getOutbox().getMaximumRecoveryDays())))) {
                markError(entry, "retry_limit_or_recovery_window_expired");
                return;
            }

            if (claim.previousStatus() == AuditOutboxStatus.WAITING_AUDIT) {
                checkAuditService(entry);
            } else {
                uploadAndWait(entry);
            }
        } catch (RuntimeException failure) {
            LOGGER.error("Audit outbox processing failed: eventId={}", identifier, failure);
        }
    }

    private void checkAuditService(AuditOutboxEntity entry) {
        try {
            AuditServiceClient.Result result = auditServiceClient.getStatus(entry.getIdentifier());
            if (result == AuditServiceClient.Result.PERSISTED) {
                remove(entry.getIdentifier());
                return;
            }
            boolean uploaded = uploadObject(entry);
            recordFailure(entry, uploaded ? AuditOutboxStatus.WAITING_AUDIT : AuditOutboxStatus.PENDING,
                    "not_persisted");
        } catch (RuntimeException failure) {
            recordFailure(entry, AuditOutboxStatus.WAITING_AUDIT, failure.getClass().getSimpleName());
        }
    }

    private void uploadAndWait(AuditOutboxEntity entry) {
        if (uploadObject(entry)) {
            Duration delay = nextDelay(entry.getAttempts());
            transaction.executeWithoutResult(status -> repository.waitForAudit(entry.getIdentifier(),
                    AuditOutboxStatus.PROCESSING, AuditOutboxStatus.WAITING_AUDIT, Instant.now().plus(delay)));
            return;
        }
        recordFailure(entry, AuditOutboxStatus.PENDING, "upload_failed");
    }

    private boolean uploadObject(AuditOutboxEntity entry) {
        ObjectReference reference = null;
        byte[] content = null;
        Map<String, String> metadata = null;
        try {
            if (entry.getPayload() == null || !entry.getPayload().isObject()) {
                throw new IllegalArgumentException("Audit snapshot must be a JSON object");
            }
            content = objectMapper.writeValueAsBytes(entry.getPayload());
            String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(content));
            metadata = objectMetadata(entry, sha256);
            String key = objectKey(entry.getMetadata());
            reference = ObjectReference.current(properties.getOutbox().getDestination(), key);
            UploadRequest request = new UploadRequest(properties.getOutbox().getDestination(), key,
                    content.length, new ObjectHeaders("application/json", null, null, null, null),
                    metadata, WriteMode.OVERWRITE);
            UploadResult result = objectStorageClient.upload(request, new ByteArrayInputStream(content));
            if (result == null || result.sizeBytes() != content.length) {
                throw new IllegalStateException("Object Storage returned an invalid upload result");
            }
            return true;
        } catch (Exception failure) {
            if (failure instanceof RuntimeException uploadFailure && reference != null && content != null
                    && metadata != null && storedObjectMatches(reference, content.length, metadata, uploadFailure)) {
                return true;
            }
            LOGGER.warn("Audit outbox upload failed: eventId={}, resourceId={}, errorType={}",
                    entry.getIdentifier(), resourceIdentifier(entry.getMetadata()), failure.getClass().getSimpleName());
            return false;
        }
    }

    private boolean storedObjectMatches(
            ObjectReference reference, long contentLength, Map<String, String> expectedMetadata,
            RuntimeException uploadFailure) {
        try {
            if (!objectStorageClient.exists(reference)) return false;
            br.com.portalmanager.platform.library.objectstorage.api.contract.response.ObjectMetadata stored =
                    objectStorageClient.head(reference);
            return stored.sizeBytes() == contentLength
                    && stored.metadata().entrySet().containsAll(expectedMetadata.entrySet());
        } catch (RuntimeException verificationFailure) {
            uploadFailure.addSuppressed(verificationFailure);
            return false;
        }
    }

    /** Snapshot bytes and business metadata are kept separate so HEAD is sufficient for ingestion. */
    private Map<String, String> objectMetadata(AuditOutboxEntity entry, String sha256) {
        if (entry.getMetadata() == null || !entry.getMetadata().isObject() || entry.getCreatedAt() == null) {
            throw new IllegalArgumentException("Audit metadata and original outbox timestamp are required");
        }
        String businessMetadata = objectMapper.writer().with(JsonWriteFeature.ESCAPE_NON_ASCII)
                .without(tools.jackson.databind.SerializationFeature.INDENT_OUTPUT)
                .writeValueAsString(entry.getMetadata());
        Map<String, String> headers = Map.of(
                "audit-format-version", "2",
                "audit-event-id", entry.getIdentifier(),
                "audit-sha256", sha256,
                "audit-outbox-created-at", entry.getCreatedAt().toString(),
                "audit-metadata", businessMetadata);
        int sizeBytes = headers.entrySet().stream().mapToInt(header ->
                header.getKey().getBytes(StandardCharsets.UTF_8).length
                        + header.getValue().getBytes(StandardCharsets.UTF_8).length).sum();
        if (sizeBytes > 2048) throw new IllegalArgumentException("Audit object metadata exceeds the S3 2048-byte limit");
        return headers;
    }

    private void recordFailure(AuditOutboxEntity entry, AuditOutboxStatus nextStatus, String reason) {
        int nextAttempt = entry.getAttempts() + 1;
        Instant now = Instant.now();
        boolean exhausted = nextAttempt >= properties.getOutbox().getMaximumAttempts()
                || !now.isBefore(entry.getCreatedAt().plus(Duration.ofDays(
                        properties.getOutbox().getMaximumRecoveryDays())));
        AuditOutboxStatus status = exhausted ? AuditOutboxStatus.ERROR : nextStatus;
        Duration delay = exhausted ? Duration.ofDays(properties.getOutbox().getErrorRetentionDays()) : nextDelay(nextAttempt);
        transaction.executeWithoutResult(tx -> repository.scheduleRetry(entry.getIdentifier(),
                AuditOutboxStatus.PROCESSING, status, now.plus(delay)));
        LOGGER.warn("Audit outbox attempt failed: eventId={}, attempt={}, nextStatus={}, reason={}",
                entry.getIdentifier(), nextAttempt, status, reason);
    }

    private Duration nextDelay(int attempts) {
        return attempts >= properties.getOutbox().getInitialAttempts()
                ? properties.getOutbox().getDailyRetryDelay()
                : properties.getOutbox().getShortRetryDelay();
    }

    private void markError(AuditOutboxEntity entry, String reason) {
        Instant now = Instant.now();
        transaction.executeWithoutResult(status -> repository.markError(entry.getIdentifier(),
                AuditOutboxStatus.PROCESSING, AuditOutboxStatus.ERROR,
                now.plus(Duration.ofDays(properties.getOutbox().getErrorRetentionDays()))));
        LOGGER.error("Audit outbox entered ERROR: eventId={}, attempts={}, reason={}",
                entry.getIdentifier(), entry.getAttempts(), reason);
    }

    private void remove(String identifier) {
        transaction.executeWithoutResult(status -> repository.deleteByIdentifier(identifier));
    }

    private String objectKey(JsonNode metadata) {
        JsonNode service = metadata.get("service");
        JsonNode identifier = metadata.get("resourceIdentifier");
        if (service == null || !service.isTextual() || service.asText().isBlank()
                || identifier == null || !identifier.isTextual() || identifier.asText().isBlank()) {
            throw new IllegalArgumentException("Audit object key requires service and resourceIdentifier");
        }
        String prefix = properties.getOutbox().getKeyPrefix();
        String separator = prefix.endsWith("/") ? "" : "/";
        return prefix + separator + service.asText() + "/" + identifier.asText() + ".json";
    }

    private String resourceIdentifier(JsonNode metadata) {
        JsonNode identifier = metadata == null ? null : metadata.get("resourceIdentifier");
        return identifier == null || identifier.isNull() ? null : identifier.asText();
    }

    private Pageable firstPage() { return page(properties.getOutbox().getBatchSize()); }

    private Pageable page(int size) {
        return PageRequest.of(0, size, Sort.by("createdAt").ascending().and(Sort.by("id").ascending()));
    }

    private record ClaimResult(AuditOutboxEntity entry, AuditOutboxStatus previousStatus, int attempts) { }
}
