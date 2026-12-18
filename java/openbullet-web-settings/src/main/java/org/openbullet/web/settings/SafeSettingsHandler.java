package org.openbullet.web.settings;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import org.openbullet.settings.UiSettingsReader;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.regex.Pattern;

/** Mount on a trusted host over HTTPS. This handler exposes only the restricted settings view. */
public final class SafeSettingsHandler implements HttpHandler {
    public static final String PATH = "/api/v1/settings/safe";
    private static final Pattern BEARER = Pattern.compile("(?i:Bearer) +([a-zA-Z0-9._~+/-]+=*)");

    /** Validate the token and resolve current account state on each request. Never trust client role headers. */
    @FunctionalInterface
    public interface AccessProvider {
        Access verify(String bearerToken) throws IOException;
    }

    public sealed interface Access permits Decision, Guest {}
    public enum Decision implements Access { ADMIN, INVALID_TOKEN, INVALID_ROLE, UNKNOWN_GUEST, FORBIDDEN }

    /** Only for a verified, existing guest. The host converts its account timestamp to an instant. */
    public record Guest(Instant expiresAt) implements Access {
        public Guest { Objects.requireNonNull(expiresAt); }
    }

    private final UiSettingsReader reader;
    private final AccessProvider provider;
    private final Clock clock;

    public SafeSettingsHandler(UiSettingsReader reader, AccessProvider provider) {
        this(reader, provider, Clock.systemUTC());
    }

    SafeSettingsHandler(UiSettingsReader reader, AccessProvider provider, Clock clock) {
        this.reader = Objects.requireNonNull(reader);
        this.provider = Objects.requireNonNull(provider);
        this.clock = Objects.requireNonNull(clock);
    }

    @Override public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getResponseHeaders();
            headers.set("Content-Type", "application/json; charset=utf-8");
            headers.set("Cache-Control", "no-store");
            headers.set("X-Content-Type-Options", "nosniff");
            // HttpServer uses prefix matching. Reject extra segments and encoded aliases.
            if (!PATH.equals(exchange.getRequestURI().getRawPath())) {
                error(exchange, 404, "NOT_FOUND");
                return;
            }
            if (!"GET".equals(exchange.getRequestMethod())) {
                headers.set("Allow", "GET");
                error(exchange, 405, "METHOD_NOT_ALLOWED");
                return;
            }
            var tokens = exchange.getRequestHeaders().get("Authorization");
            if (tokens == null) {
                error(exchange, 401, "MISSING_AUTH_TOKEN");
                return;
            }
            var bearer = BEARER.matcher(tokens.getFirst());
            if (tokens.size() != 1 || !bearer.matches()) {
                error(exchange, 401, "INVALID_AUTH_TOKEN");
                return;
            }
            Access access;
            try {
                access = Objects.requireNonNull(provider.verify(bearer.group(1)));
            } catch (IOException | RuntimeException unavailable) {
                error(exchange, 503, "AUTH_UNAVAILABLE");
                return;
            }
            switch (access) {
                case Decision.INVALID_TOKEN -> { error(exchange, 401, "INVALID_AUTH_TOKEN"); return; }
                case Decision.INVALID_ROLE -> { error(exchange, 401, "INVALID_ROLE"); return; }
                case Decision.UNKNOWN_GUEST -> { error(exchange, 401, "INVALID_GUEST_ACCOUNT"); return; }
                case Decision.FORBIDDEN -> { error(exchange, 403, "FORBIDDEN"); return; }
                case Guest guest -> {
                    if (guest.expiresAt().isBefore(clock.instant())) {
                        error(exchange, 401, "EXPIRED_GUEST_ACCOUNT");
                        return;
                    }
                }
                case Decision.ADMIN -> { }
            }
            String body;
            try {
                body = reader.load().limitedWebJson();
            } catch (IOException | RuntimeException invalid) {
                error(exchange, 500, "SETTINGS_UNAVAILABLE");
                return;
            }
            send(exchange, 200, body);
        }
    }

    private static void error(HttpExchange exchange, int status, String code) throws IOException {
        if (status == 401) exchange.getResponseHeaders().set("WWW-Authenticate", "Bearer");
        send(exchange, status, "{\"errorCode\":\"" + code
                + "\",\"message\":\"Settings request failed\",\"details\":null}");
    }

    private static void send(HttpExchange exchange, int status, String body) throws IOException {
        var bytes = body.getBytes(StandardCharsets.UTF_8);
        if ("HEAD".equals(exchange.getRequestMethod())) {
            exchange.sendResponseHeaders(status, -1);
            return;
        }
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
    }
}
