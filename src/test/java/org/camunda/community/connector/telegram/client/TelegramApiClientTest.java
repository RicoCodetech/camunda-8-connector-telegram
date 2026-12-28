package org.camunda.community.connector.telegram.client;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.camunda.connector.api.error.ConnectorException;
import io.camunda.connector.api.error.ConnectorRetryException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TelegramApiClientTest {

  private record StubResponse(int status, String body) {}

  private record CapturedRequest(String method, String path, String contentType, String body) {}

  private final ObjectMapper mapper = new ObjectMapper();
  private final AtomicReference<StubResponse> stub = new AtomicReference<>();
  private final AtomicReference<CapturedRequest> captured = new AtomicReference<>();

  private HttpServer server;
  private TelegramApiClient client;

  @BeforeEach
  void setUp() throws IOException {
    server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
    server.createContext(
        "/",
        exchange -> {
          byte[] body = exchange.getRequestBody().readAllBytes();
          captured.set(
              new CapturedRequest(
                  exchange.getRequestMethod(),
                  exchange.getRequestURI().getPath(),
                  exchange.getRequestHeaders().getFirst("Content-Type"),
                  new String(body, StandardCharsets.UTF_8)));
          StubResponse response = stub.get();
          exchange.getResponseHeaders().add("Content-Type", "application/json");
          byte[] out = response.body().getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(response.status(), out.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
          }
        });
    server.start();
    client =
        new TelegramApiClient(
            mapper,
            URI.create("http://localhost:" + server.getAddress().getPort() + "/"),
            Duration.ofSeconds(5),
            Duration.ofSeconds(5));
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void postJson_success_parsesResultAndSendsRequest() {
    stub.set(new StubResponse(200, "{\"ok\":true,\"result\":{\"message_id\":42}}"));

    Map<String, Object> result =
        client.postJson("sendMessage", "TOKEN", Map.of("chat_id", "123", "text", "hi"), Map.class);

    assertThat(result).containsEntry("message_id", 42);

    CapturedRequest request = captured.get();
    assertThat(request.method()).isEqualTo("POST");
    assertThat(request.path()).isEqualTo("/botTOKEN/sendMessage");
    assertThat(request.contentType()).startsWith("application/json");
    assertThat(request.body()).contains("\"chat_id\":\"123\"").contains("\"text\":\"hi\"");
  }

  @Test
  void postJson_clientError_mapsToConnectorException() {
    stub.set(
        new StubResponse(400, "{\"ok\":false,\"error_code\":400,\"description\":\"Bad Request: chat not found\"}"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorException.class)
        .isNotInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e -> {
              ConnectorException exception = (ConnectorException) e;
              assertThat(exception.getErrorCode()).isEqualTo("TELEGRAM_API_ERROR");
              assertThat(exception.getMessage()).contains("chat not found");
            });
  }

  @Test
  void postJson_rateLimited_usesTelegramRetryAfter() {
    stub.set(
        new StubResponse(
            429,
            "{\"ok\":false,\"error_code\":429,\"description\":\"Too Many Requests\",\"parameters\":{\"retry_after\":7}}"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e -> {
              ConnectorRetryException exception = (ConnectorRetryException) e;
              assertThat(exception.getErrorCode()).isEqualTo("TELEGRAM_RATE_LIMITED");
              assertThat(exception.getBackoffDuration()).isEqualTo(Duration.ofSeconds(7));
              assertThat(exception.getRetries()).isNull();
            });
  }

  @Test
  void postJson_rateLimitedWithoutRetryAfter_fallsBackToDefault() {
    stub.set(
        new StubResponse(429, "{\"ok\":false,\"error_code\":429,\"description\":\"Too Many Requests\"}"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e ->
                assertThat(((ConnectorRetryException) e).getBackoffDuration())
                    .isEqualTo(Duration.ofSeconds(30)));
  }

  @Test
  void postJson_rateLimited_withNonJsonBody_isRetryableWithFallback() {
    stub.set(new StubResponse(429, "<html>Too Many Requests</html>"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e -> {
              ConnectorRetryException exception = (ConnectorRetryException) e;
              assertThat(exception.getErrorCode()).isEqualTo("TELEGRAM_RATE_LIMITED");
              assertThat(exception.getBackoffDuration()).isEqualTo(Duration.ofSeconds(30));
            });
  }

  @Test
  void postJson_serverError_withNonJsonBody_isRetryable() {
    stub.set(new StubResponse(503, "<html>Service Unavailable</html>"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e -> {
              ConnectorRetryException exception = (ConnectorRetryException) e;
              assertThat(exception.getErrorCode()).isEqualTo("TELEGRAM_SERVER_ERROR");
              assertThat(exception.getBackoffDuration()).isEqualTo(Duration.ofSeconds(5));
              assertThat(exception.getMessage()).contains("HTTP 503");
            });
  }

  @Test
  void postJson_serverError_isRetryable() {
    stub.set(
        new StubResponse(500, "{\"ok\":false,\"error_code\":500,\"description\":\"Internal Server Error\"}"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e -> {
              ConnectorRetryException exception = (ConnectorRetryException) e;
              assertThat(exception.getErrorCode()).isEqualTo("TELEGRAM_SERVER_ERROR");
              assertThat(exception.getBackoffDuration()).isEqualTo(Duration.ofSeconds(5));
            });
  }

  @Test
  void postJson_okFalse_withHttp200_stillThrows() {
    stub.set(
        new StubResponse(200, "{\"ok\":false,\"error_code\":400,\"description\":\"Bad Request: invalid input\"}"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorException.class)
        .satisfies(
            e ->
                assertThat(((ConnectorException) e).getErrorCode())
                    .isEqualTo("TELEGRAM_API_ERROR"));
  }

  @Test
  void postJson_malformedResponse_isNotRetryable() {
    stub.set(new StubResponse(200, "not a json"));

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorException.class)
        .isNotInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e ->
                assertThat(((ConnectorException) e).getErrorCode())
                    .isEqualTo("TELEGRAM_INVALID_RESPONSE"));
  }

  @Test
  void postJson_connectionFailure_isRetryable() {
    server.stop(0);

    assertThatThrownBy(() -> client.postJson("sendMessage", "TOKEN", Map.of(), Map.class))
        .isInstanceOf(ConnectorRetryException.class)
        .satisfies(
            e ->
                assertThat(((ConnectorRetryException) e).getErrorCode())
                    .isEqualTo("TELEGRAM_CONNECTION_ERROR"));
  }
}
