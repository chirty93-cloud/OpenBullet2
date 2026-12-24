package org.openbullet.web.settings;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.IOException;

/** Port of HealthController.HealthCheck. Liveness only, without configuration or database probes. */
public final class HealthHandler implements HttpHandler {
    public static final String PATH = "/api/v1/health";

    @Override public void handle(HttpExchange exchange) throws IOException {
        try (exchange) {
            var headers = exchange.getResponseHeaders();
            headers.set("Cache-Control", "no-store");
            int status = 200;
            if (!PATH.equals(exchange.getRequestURI().getRawPath())) {
                status = 404;
            } else if (!exchange.getRequestMethod().equals("GET")) {
                headers.set("Allow", "GET");
                status = 405;
            }
            exchange.sendResponseHeaders(status, -1);
        }
    }
}
