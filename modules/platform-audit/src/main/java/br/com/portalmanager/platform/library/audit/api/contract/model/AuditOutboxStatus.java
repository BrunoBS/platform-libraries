package br.com.portalmanager.platform.library.audit.api.contract.model;

/** Technical delivery state used by the audit outbox processor. */
public enum AuditOutboxStatus {
    PENDING,
    PROCESSING,
    WAITING_AUDIT,
    RETRY,
    ERROR
}
