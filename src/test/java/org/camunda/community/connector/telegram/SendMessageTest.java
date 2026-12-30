package org.camunda.community.connector.telegram;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import io.camunda.connector.api.error.ConnectorException;
import io.camunda.connector.runtime.core.outbound.operation.ConnectorOperations;
import io.camunda.connector.runtime.core.outbound.operation.OutboundConnectorOperationFunction;
import io.camunda.connector.runtime.test.outbound.OutboundConnectorContextBuilder;
import io.camunda.connector.validation.impl.DefaultValidationProvider;
import org.camunda.community.connector.telegram.client.TelegramApiClient;
import org.camunda.community.connector.telegram.model.SendMessageResponse;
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

/**
 * Unit test for the {@code sendMessage} operation: it exercises the connector against a local
 * {@link HttpServer} that plays the role of the Telegram Bot API, so no network or real token is
 * needed. It verifies both directions of the mapping: the request (camelCase → snake_case) and
 * the response (Telegram JSON → {@link SendMessageResponse}).
 */
class SendMessageTest {

  private record StubResponse(int status, String body) {}

  private record CapturedRequest(String method, String path, String body) {}

  private final ObjectMapper mapper = new ObjectMapper();
  private final AtomicReference<StubResponse> stub = new AtomicReference<>();
  private final AtomicReference<CapturedRequest> captured = new AtomicReference<>();

  private HttpServer server;
  private OutboundConnectorOperationFunction function;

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
                  new String(body, StandardCharsets.UTF_8)));
          StubResponse response = stub.get();
          byte[] out = response.body().getBytes(StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(response.status(), out.length);
          try (OutputStream os = exchange.getResponseBody()) {
            os.write(out);
          }
        });
    server.start();

    var client =
        new TelegramApiClient(
            mapper,
            URI.create("http://localhost:" + server.getAddress().getPort() + "/"),
            Duration.ofSeconds(5),
            Duration.ofSeconds(5));
    var connector = new TelegramConnector(client);
    var operations =
        ConnectorOperations.from(connector, mapper, new DefaultValidationProvider());
    function = new OutboundConnectorOperationFunction(operations);
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  private Object execute(Map<String, Object> variables) {
    var context =
        OutboundConnectorContextBuilder.create()
            .variables(variables)
            .header("operation", "sendMessage")
            .build();
    return function.execute(context);
  }

  @Test
  void sendMessage_success_sendsRequiredFieldsAndParsesResponse() {
    stub.set(
        new StubResponse(200, "{\"ok\":true,\"result\":{\"message_id\":42,\"date\":1710000000}}"));

    Object result =
        execute(
            Map.of(
                "chatId", "123",
                "text", "hola",
                "authentication", Map.of("token", "t-123")));

    assertThat(result).isInstanceOf(SendMessageResponse.class);
    SendMessageResponse response = (SendMessageResponse) result;
    assertThat(response.messageId()).isEqualTo(42L);
    assertThat(response.date()).isEqualTo(1710000000L);

    CapturedRequest request = captured.get();
    assertThat(request.method()).isEqualTo("POST");
    assertThat(request.path()).isEqualTo("/bott-123/sendMessage");
    assertThat(request.body())
        .contains("\"chat_id\":\"123\"")
        .contains("\"text\":\"hola\"")
        .doesNotContain("parse_mode")
        .doesNotContain("disable_notification");
  }

  @Test
  void sendMessage_withOptionalFields_mapsValuesToSnakeCase() {
    stub.set(new StubResponse(200, "{\"ok\":true,\"result\":{\"message_id\":7,\"date\":1}}"));

    execute(
        Map.of(
            "chatId", "@mychannel",
            "text", "**bold**",
            "parseMode", "MARKDOWN_V2",
            "disableNotification", true,
            "authentication", Map.of("token", "secret")));

    CapturedRequest request = captured.get();
    assertThat(request.body())
        .contains("\"chat_id\":\"@mychannel\"")
        .contains("\"text\":\"**bold**\"")
        .contains("\"parse_mode\":\"MarkdownV2\"")
        .contains("\"disable_notification\":true");
  }

  @Test
  void sendMessage_clientError_propagatesConnectorException() {
    stub.set(
        new StubResponse(
            400, "{\"ok\":false,\"error_code\":400,\"description\":\"Bad Request: chat not found\"}"));

    assertThatThrownBy(
            () ->
                execute(
                    Map.of(
                        "chatId", "123",
                        "text", "x",
                        "authentication", Map.of("token", "t"))))
        .isInstanceOf(ConnectorException.class)
        .satisfies(
            e ->
                assertThat(((ConnectorException) e).getErrorCode())
                    .isEqualTo("TELEGRAM_API_ERROR"));
  }
}
