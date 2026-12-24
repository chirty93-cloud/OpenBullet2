package org.openbullet.web.settings;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvFileSource;
import org.junit.jupiter.params.provider.CsvSource;
import org.openbullet.settings.UiSettingsReader;
import org.openbullet.settings.UserDataDirectoryProvider;
import org.openbullet.settings.UserDataSettingsOptions;
import org.openbullet.web.settings.SafeSettingsHandler.Decision;
import org.openbullet.web.settings.SafeSettingsHandler.Guest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.openbullet.web.settings.SafeSettingsHandler.PATH;

class SafeSettingsHandlerTest {
    @TempDir Path root;
    private static final Instant NOW = Instant.parse("2026-01-01T00:00:00Z");
    private final AtomicInteger checks = new AtomicInteger();
    private HttpServer server;
    private HttpClient client;
    private Path document;
    private String url;

    @BeforeEach void start() throws Exception {
        var directories = new UserDataDirectoryProvider(root, new UserDataSettingsOptions());
        document = directories.getPath("OpenBulletSettings.json");
        var handler = new SafeSettingsHandler(new UiSettingsReader(directories), token -> {
            checks.incrementAndGet();
            return switch (token) {
                case "admin" -> Decision.ADMIN;
                case "active" -> new Guest(NOW.plusSeconds(1));
                case "boundary" -> new Guest(NOW);
                case "expired" -> new Guest(NOW.minusSeconds(1));
                case "deleted" -> Decision.UNKNOWN_GUEST;
                case "unsupported" -> Decision.INVALID_ROLE;
                case "denied" -> Decision.FORBIDDEN;
                case "unavailable" -> throw new IOException("private-host-error");
                case "empty" -> null;
                default -> Decision.INVALID_TOKEN;
            };
        }, Clock.fixed(NOW, ZoneOffset.UTC));
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext(PATH, handler);
        server.createContext(HealthHandler.PATH, new HealthHandler());
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + PATH;
        client = HttpClient.newHttpClient();
    }

    @AfterEach void stop() {
        server.stop(0);
        client.close();
    }

    private void save(String json) throws IOException {
        Files.createDirectories(document.getParent());
        Files.writeString(document, json);
    }

    private HttpResponse<String> send(String method, String suffix, String... headers) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url + suffix))
                .method(method, HttpRequest.BodyPublishers.noBody())
                .timeout(java.time.Duration.ofSeconds(10)).header("X-Role", "Admin");
        for (String header : headers) request.header("Authorization", header);
        var response = client.send(request.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("application/json; charset=utf-8", response.headers().firstValue("Content-Type").orElseThrow());
        assertFalse(response.body().contains("private-"));
        assertFalse(response.body().contains("local-only"));
        return response;
    }

    private void error(HttpResponse<String> response, int status, String code) {
        assertEquals(status, response.statusCode());
        var json = JsonParser.parseString(response.body()).getAsJsonObject();
        assertEquals(Set.of("errorCode", "message", "details"), json.keySet());
        assertEquals(code, json.get("errorCode").getAsString());
        assertTrue(json.get("details").isJsonNull());
        if (status == 401) assertEquals("Bearer", response.headers().firstValue("WWW-Authenticate").orElseThrow());
    }

    @ParameterizedTest
    @CsvFileSource(resources = "/safe-settings.tsv", delimiter = '\t', quoteCharacter = '\'')
    void bothRolesReceiveOnlyTheSafeDto(String input, String limited, String appearance) throws Exception {
        save(input);
        for (String auth : new String[]{"Bearer admin", "bearer active"}) {
            var response = send("GET", "", auth);
            assertEquals(200, response.statusCode());
            var body = JsonParser.parseString(response.body());
            assertEquals(JsonParser.parseString(limited), body);
            matchesSchema(body, contract().getAsJsonObject("components").getAsJsonObject("schemas")
                    .getAsJsonObject("SafeOpenBulletSettingsDto"));
            assertNotEquals(JsonParser.parseString(appearance), JsonParser.parseString(response.body()));
        }
        assertEquals(2, checks.get());
        assertEquals(input, Files.readString(document));
    }

    @ParameterizedTest
    @CsvSource({"invalid,401,INVALID_AUTH_TOKEN", "expired,401,EXPIRED_GUEST_ACCOUNT",
            "deleted,401,INVALID_GUEST_ACCOUNT", "unsupported,401,INVALID_ROLE", "denied,403,FORBIDDEN",
            "unavailable,503,AUTH_UNAVAILABLE", "empty,503,AUTH_UNAVAILABLE"})
    void refusesBeforeLoadingSettings(String token, int status, String code) throws Exception {
        save("{private-broken");
        error(send("GET", "", "Bearer " + token), status, code);
        assertEquals(1, checks.get());
    }

    @Test void cannotSupplyIdentityInUrlOrRoleHeader() throws Exception {
        error(send("GET", "?role=Admin&token=admin"), 401, "MISSING_AUTH_TOKEN");
        error(send("GET", "", "Basic admin"), 401, "INVALID_AUTH_TOKEN");
        error(send("GET", "", "Bearer admin", "Bearer active"), 401, "INVALID_AUTH_TOKEN");
        error(send("GET", "", "Bearer admin extra"), 401, "INVALID_AUTH_TOKEN");
        assertEquals(0, checks.get());
    }

    @Test void matchesGuestFilterAtEqualityAndReloadsSettingsWithoutSqlite() throws Exception {
        var before = send("GET", "", "Bearer boundary");
        assertEquals(200, before.statusCode());
        assertFalse(Files.exists(document.getParent()));
        save("{\"CustomizationSettings\":{\"WordWrap\":true}}");
        var after = send("GET", "", "Bearer boundary");
        assertEquals(200, after.statusCode());
        assertNotEquals(before.body(), after.body());
        assertFalse(Files.exists(document.resolveSibling("OpenBullet.db")));
    }

    @Test void doesNotDiscloseParseErrors() throws Exception {
        save("{private-broken");
        error(send("GET", "", "Bearer admin"), 500, "SETTINGS_UNAVAILABLE");
    }

    @Test void rejectsWritesAndPrefixMatches() throws Exception {
        var post = send("POST", "", "Bearer admin");
        error(post, 405, "METHOD_NOT_ALLOWED");
        assertEquals("GET", post.headers().firstValue("Allow").orElseThrow());
        error(send("GET", "/extra", "Bearer admin"), 404, "NOT_FOUND");
        error(send("GET", "%2Fextra", "Bearer admin"), 404, "NOT_FOUND");
        assertEquals(0, checks.get());
    }

    private static JsonObject contract() throws IOException {
        try (var stream = SafeSettingsHandlerTest.class.getResourceAsStream("/openapi.json")) {
            return JsonParser.parseString(new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
        }
    }

    // Only the closed objects, enums and scalar types used by the restricted response.
    private static void matchesSchema(JsonElement value, JsonObject schema) {
        switch (schema.get("type").getAsString()) {
            case "object" -> {
                var fields = schema.getAsJsonObject("properties");
                assertEquals(fields.keySet(), value.getAsJsonObject().keySet());
                assertFalse(schema.get("additionalProperties").getAsBoolean());
                var required = schema.getAsJsonArray("required");
                assertEquals(fields.size(), required.size());
                for (String key : fields.keySet()) {
                    assertTrue(required.contains(new com.google.gson.JsonPrimitive(key)));
                    matchesSchema(value.getAsJsonObject().get(key), fields.getAsJsonObject(key));
                }
            }
            case "string" -> assertTrue(schema.getAsJsonArray("enum").contains(value));
            case "boolean" -> assertTrue(value.getAsJsonPrimitive().isBoolean());
            case "integer" -> {
                assertTrue(value.getAsJsonPrimitive().isNumber());
                int number = value.getAsBigDecimal().intValueExact();
                assertTrue(number >= schema.get("minimum").getAsInt() && number <= schema.get("maximum").getAsInt());
            }
            default -> fail("Unexpected schema type");
        }
    }

    private HttpResponse<String> health(String method, String suffix) throws Exception {
        var uri = URI.create(url).resolve(HealthHandler.PATH + suffix);
        return client.send(HttpRequest.newBuilder(uri).timeout(java.time.Duration.ofSeconds(5))
                .method(method, HttpRequest.BodyPublishers.noBody()).build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test void livenessHasNoBodyOrIdentityAndStorageDependencies() throws Exception {
        save("invalid private-document");
        var response = health("GET", "");
        assertEquals(200, response.statusCode());
        assertEquals("", response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals(0, checks.get());
        assertEquals(401, send("GET", "").statusCode());
    }

    @Test void livenessRejectsWritesAndPathAliases() throws Exception {
        var response = health("POST", "");
        assertEquals(405, response.statusCode());
        assertEquals("GET", response.headers().firstValue("Allow").orElseThrow());
        for (String suffix : Set.of("/extra", "%2Fextra", "check")) {
            var alias = health("GET", suffix);
            assertEquals(404, alias.statusCode());
            // The host may reject unmatched prefixes before dispatching to the handler.
            if (alias.headers().firstValue("Cache-Control").isPresent()) assertEquals("", alias.body());
        }
    }

    @Test void packagedContractKeepsBearerOnSettingsOnly() throws Exception {
        var api = contract();
        var paths = api.getAsJsonObject("paths");
        assertEquals(Set.of(PATH, HealthHandler.PATH), paths.keySet());
        var health = paths.getAsJsonObject(HealthHandler.PATH);
        assertEquals(Set.of("get"), health.keySet());
        var probe = health.getAsJsonObject("get");
        assertTrue(probe.getAsJsonArray("security").isEmpty());
        assertFalse(probe.getAsJsonObject("responses").getAsJsonObject("200").has("content"));
        assertEquals(Set.of("get"), paths.getAsJsonObject(PATH).keySet());
        var get = paths.getAsJsonObject(PATH).getAsJsonObject("get");
        assertEquals(JsonParser.parseString("[{\"bearerAuth\":[]}]"), get.get("security"));
        assertEquals(Set.of("200", "401", "403", "500", "503"), get.getAsJsonObject("responses").keySet());
        var success = get.getAsJsonObject("responses").getAsJsonObject("200");
        assertEquals("#/components/schemas/SafeOpenBulletSettingsDto", success.getAsJsonObject("content")
                .getAsJsonObject("application/json").getAsJsonObject("schema").get("$ref").getAsString());
    }
}
