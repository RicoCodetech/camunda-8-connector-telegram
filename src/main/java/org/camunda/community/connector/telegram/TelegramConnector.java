package org.camunda.community.connector.telegram;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.camunda.connector.api.annotation.Operation;
import io.camunda.connector.api.annotation.OutboundConnector;
import io.camunda.connector.api.annotation.Variable;
import io.camunda.connector.api.outbound.OutboundConnectorProvider;
import io.camunda.connector.generator.java.annotation.ElementTemplate;
import org.camunda.community.connector.telegram.client.TelegramApiClient;
import org.camunda.community.connector.telegram.model.SendMessageRequest;
import org.camunda.community.connector.telegram.model.SendMessageResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;

@OutboundConnector(name = "Telegram Bot Connector", type = "io.camunda:telegram:1")
@ElementTemplate(
    id = "io.camunda.connectors.telegram.outbound.v1",
    name = "Telegram Bot Connector",
    version = 1,
    description = "Send messages and documents to Telegram chats via the Telegram Bot API.",
    icon = "icon.svg",
    documentationRef =
        "https://docs.camunda.io/docs/components/connectors/custom-built-connectors/connector-sdk/"
)
public class TelegramConnector implements OutboundConnectorProvider {

  private static final Logger LOGGER = LoggerFactory.getLogger(TelegramConnector.class);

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
