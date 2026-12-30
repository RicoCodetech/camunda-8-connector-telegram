package org.camunda.community.connector.telegram;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.camunda.connector.api.annotation.Operation;
import io.camunda.connector.api.annotation.OutboundConnector;
import io.camunda.connector.api.annotation.Variable;
import io.camunda.connector.api.document.Document;
import io.camunda.connector.api.error.ConnectorException;
import io.camunda.connector.api.error.ConnectorRetryExceptionBuilder;
import io.camunda.connector.api.outbound.OutboundConnectorProvider;
import io.camunda.connector.generator.java.annotation.ElementTemplate;
import org.camunda.community.connector.telegram.client.TelegramApiClient;
import org.camunda.community.connector.telegram.model.DocumentProcessRequest;
import org.camunda.community.connector.telegram.model.DocumentProcessResponse;
import org.camunda.community.connector.telegram.model.EchoRequest;
import org.camunda.community.connector.telegram.model.EchoResponse;
import org.camunda.community.connector.telegram.model.SendMessageRequest;
import org.camunda.community.connector.telegram.model.SendMessageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;

@OutboundConnector(name = "Telegram Connector", type = "io.camunda:telegram:1")
@ElementTemplate(
    id = "io.camunda.connectors.telegram.v1",
    name = "Telegram Connector",
    version = 1,
    description = "Send messages and documents to Telegram chats via the Telegram Bot API.",
    icon = "icon.svg",
    documentationRef =
        "https://docs.camunda.io/docs/components/connectors/custom-built-connectors/connector-sdk/"
)
public class TelegramConnector implements OutboundConnectorProvider {

  private static final Logger LOGGER = LoggerFactory.getLogger(TelegramConnector.class);

  // Just for demonstration purposes, retries should be managed properly in a real connector
  private static int RETRIES = 3;

  private final TelegramApiClient client;

  /** Used by the connector runtime, which instantiates connectors via a no-arg constructor. */
  public TelegramConnector() {
    this(new TelegramApiClient(new ObjectMapper(), URI.create("https://api.telegram.org")));
  }

  /** Package-private constructor so tests can point the client at a local HTTP server. */
  TelegramConnector(TelegramApiClient client) {
    this.client = client;
  }

  @Operation(id = "sendMessage", name = "Send message")
  public SendMessageResponse sendMessage(@Variable SendMessageRequest request) {
    LOGGER.info("Sending Telegram message to chat {}", request.chatId());

    SendMessagePayload payload =
        new SendMessagePayload(
            request.chatId(),
            request.text(),
            request.parseMode() == null ? null : request.parseMode().value(),
            request.disableNotification());

    return client.postJson(
        "sendMessage", request.authentication().token(), payload, SendMessageResponse.class);
  }

  @Operation(id = "echo", name = "Echo message")
  public Object echo(@Variable EchoRequest echoRequest) {
    LOGGER.info("Executing my connector with request {}", echoRequest);
    String message = echoRequest.message();
    if (message.toLowerCase().startsWith("fail")) {
      // Simulate a non-retryable error
      throw new ConnectorException("FAIL", "My property started with 'fail', was: " + message);
    } else if(message.toLowerCase().startsWith("retry")){
      // Simulate a retryable error
      throw new ConnectorRetryExceptionBuilder()
              .errorCode("RETRY")
              .message("My property started with 'retry', was: " + message)
              .retries(RETRIES--)
              .backoffDuration(Duration.ofSeconds(1))
              .build();
    }
    return new EchoResponse("Message received: " + message);
  }

  @Operation(id = "addTwoNumbers", name = "Add two numbers")
  public Object addTwoNumbers(@Variable(name = "A") int a, @Variable(name = "B") int b) {
    return a + b;
  }

  // Documents above this size are streamed to avoid loading the entire payload into the
  // shared connector-runtime heap. Tune to your runtime's heap budget.
  static final long IN_MEMORY_THRESHOLD_BYTES = 1L * 1024 * 1024; // 1 MiB
  // Hard ceiling: refuse anything larger so a single job cannot exhaust the runtime.
  static final long MAX_DOCUMENT_SIZE_BYTES = 100L * 1024 * 1024; // 100 MiB

  @Operation(id = "processDocument", name = "Process document")
  public DocumentProcessResponse processDocument(@Variable DocumentProcessRequest request) {
    Document doc = request.document();
    long size = Optional.ofNullable(doc.metadata().getSize()).orElse(-1L);

    if (size > MAX_DOCUMENT_SIZE_BYTES) {
      throw new ConnectorException(
          "DOCUMENT_TOO_LARGE",
          "Document size " + size + " exceeds limit " + MAX_DOCUMENT_SIZE_BYTES);
    }

    String strategy;
    String sha256;
    if (size >= 0 && size <= IN_MEMORY_THRESHOLD_BYTES) {
      // Small documents: in-memory bytes are simple and fine.
      strategy = "in-memory";
      sha256 = sha256(doc.asByteArray());
    } else {
      // Large or unknown size: stream to bound memory use.
      strategy = "stream";
      sha256 = sha256Stream(doc.asInputStream());
    }

    List<Document> additional = Optional.ofNullable(request.additionalDocuments()).orElse(List.of());
    return new DocumentProcessResponse(
        doc.metadata().getFileName(),
        doc.metadata().getContentType(),
        size,
        sha256,
        strategy,
        additional.size());
  }

  private static String sha256(byte[] bytes) {
    return HexFormat.of().formatHex(newSha256().digest(bytes));
  }

  private static String sha256Stream(InputStream in) {
    MessageDigest digest = newSha256();
    byte[] buf = new byte[8 * 1024];
    try (InputStream stream = in) {
      int read;
      while ((read = stream.read(buf)) != -1) {
        digest.update(buf, 0, read);
      }
    } catch (IOException e) {
      throw new ConnectorException("DOCUMENT_READ_FAILED", "Failed to read document stream", e);
    }
    return HexFormat.of().formatHex(digest.digest());
  }

  private static MessageDigest newSha256() {
    try {
      return MessageDigest.getInstance("SHA-256");
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException("SHA-256 not available", e);
    }
  }

  /**
   * Telegram wire format for {@code sendMessage}: uses {@code snake_case} keys and omits
   * {@code null} fields so optional parameters are not sent when unset.
   */
  @JsonInclude(JsonInclude.Include.NON_NULL)
  record SendMessagePayload(
      @JsonProperty("chat_id") String chatId,
      @JsonProperty("text") String text,
      @JsonProperty("parse_mode") String parseMode,
      @JsonProperty("disable_notification") Boolean disableNotification) {}
}
