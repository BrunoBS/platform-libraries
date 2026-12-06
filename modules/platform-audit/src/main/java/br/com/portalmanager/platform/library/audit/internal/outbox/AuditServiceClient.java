package br.com.portalmanager.platform.library.audit.internal.outbox;

import br.com.portalmanager.platform.library.audit.api.configuration.PlatformAuditProperties;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.util.Locale;

/** Checks whether the Audit Service committed an event before the outbox row is removed. */
public final class AuditServiceClient {
    private final RestClient restClient;
    private final String statusPath;

    public AuditServiceClient(RestClient.Builder builder, PlatformAuditProperties properties) {
        PlatformAuditProperties.AuditService configuration = properties.getAuditService();
        HttpClient httpClient = HttpClient.newBuilder().connectTimeout(configuration.getConnectTimeout()).build();
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(httpClient);
        requestFactory.setReadTimeout(configuration.getReadTimeout());
        this.restClient = builder.clone().baseUrl(configuration.getBaseUrl()).requestFactory(requestFactory).build();
        this.statusPath = properties.getAuditService().getStatusPath();
    }

    public Result getStatus(String identifier) {
        String response = restClient.get()
                .uri(statusPath, identifier)
                .retrieve()
                .body(String.class);
        if (response == null) {
            throw new IllegalStateException("Audit Service returned an empty status response");
        }
        String status = response.trim();
        if (status.length() >= 2 && status.startsWith("\"") && status.endsWith("\"")) {
            status = status.substring(1, status.length() - 1);
        }
        return switch (status.toUpperCase(Locale.ROOT)) {
            case "PERSISTED" -> Result.PERSISTED;
            case "NOT_PERSISTED" -> Result.NOT_PERSISTED;
            default -> throw new IllegalStateException("Audit Service returned an unknown event status");
        };
    }

    public enum Result { PERSISTED, NOT_PERSISTED }
}
