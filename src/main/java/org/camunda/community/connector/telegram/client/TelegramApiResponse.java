package org.camunda.community.connector.telegram.client;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.JsonNode;

/**
 * Envelope returned by the Telegram Bot API for both success and error responses.
 *
 * <p>Success: {@code {"ok":true,"result":{...}}}. Error:
 * {@code {"ok":false,"error_code":400,"description":"...","parameters":{"retry_after":5}}}.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
record TelegramApiResponse(
    boolean ok,
    JsonNode result,
    String description,
    @JsonProperty("parameters") Parameters parameters) {

  @JsonIgnoreProperties(ignoreUnknown = true)
  record Parameters(@JsonProperty("retry_after") Integer retryAfter) {}
}
