package org.camunda.community.connector.telegram.client;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.camunda.connector.api.error.ConnectorException;
import io.camunda.connector.api.error.ConnectorRetryException;
import io.camunda.connector.api.error.ConnectorRetryExceptionBuilder;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Minimal HTTP transport to the Telegram Bot API.
 *
 * <p>Builds the request URL as {@code {baseUrl}/bot{token}/{method}}, sends a JSON body
 * and translates Telegram's response (success envelope, 4xx, 429, 5xx or network failure)
 * into either the parsed result or the corresponding Camunda connector exception.
 *
 * <p>The base URL is injectable so tests can point the client at a local HTTP server.
 */
public class TelegramApiClient {

  static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(10);
  static final Duration DEFAULT_REQUEST_TIMEOUT = Duration.ofSeconds(30);
  static final Duration DEFAULT_RETRY_AFTER_FALLBACK = Duration.ofSeconds(30);
  static final Duration DEFAULT_SERVER_BACKOFF = Duration.ofSeconds(5);

  private final HttpClient httpClient;
  private final ObjectMapper objectMapper;
  private final URI baseUrl;
  private final Duration requestTimeout;

  public TelegramApiClient(ObjectMapper objectMapper, URI baseUrl) {
    this(objectMapper, baseUrl, DEFAULT_CONNECT_TIMEOUT, DEFAULT_REQUEST_TIMEOUT);
  }

  public TelegramApiClient(
      ObjectMapper objectMapper, URI baseUrl, Duration connectTimeout, Duration requestTimeout) {
    this.objectMapper = objectMapper;
    this.baseUrl = normalizeBaseUrl(baseUrl);
    this.requestTimeout = requestTimeout;
    this.httpClient = HttpClient.newBuilder().connectTimeout(connectTimeout).build();
  }

  /**
   * Sends a JSON POST request to {@code {baseUrl}/bot{token}/{method}} and returns the
   * parsed {@code result} of the Telegram response.
   *
   * @throws ConnectorException on non-retryable errors (4xx, malformed responses)
   * @throws ConnectorRetryException on 429, 5xx or network failures
   */
  public <T> T postJson(String method, String token, Object requestBody, Class<T> resultType) {
    final URI uri = baseUrl.resolve("bot" + token + "/" + method);
    final String body;
    try {
      body = objectMapper.writeValueAsString(requestBody);
    } catch (JsonProcessingException e) {
      throw new ConnectorException(
          "TELEGRAM_INVALID_REQUEST", "Failed to serialize request body to JSON", e);
    }

    final HttpRequest request =
        HttpRequest.newBuilder(uri)
            .timeout(requestTimeout)
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body))
            .build();

    final HttpResponse<String> response;
    try {
      response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    } catch (IOException e) {
      throw connectionError(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw connectionError(e);
    }

    return parseResponse(response, resultType);
  }

  private <T> T parseResponse(HttpResponse<String> response, Class<T> resultType) {
    final int status = response.statusCode();
    if (status == 429 || status >= 500) {
      // Status takes precedence over the body: proxies may answer with non-JSON error
      // pages, and those transient failures must still be retryable.
      throw mapError(status, readEnvelopeIfPossible(response.body()));
    }
    final TelegramApiResponse envelope = readEnvelope(response.body());
    if (envelope.ok()) {
      return toResult(envelope.result(), resultType);
    }
    throw mapError(status, envelope);
  }

  private TelegramApiResponse readEnvelope(String body) {
    try {
      return objectMapper.readValue(body, TelegramApiResponse.class);
    } catch (JsonProcessingException e) {
      throw new ConnectorException(
          "TELEGRAM_INVALID_RESPONSE", "Could not parse Telegram API response", e);
    }
  }

  private TelegramApiResponse readEnvelopeIfPossible(String body) {
    try {
      return objectMapper.readValue(body, TelegramApiResponse.class);
    } catch (JsonProcessingException e) {
      return null;
    }
  }

  private <T> T toResult(JsonNode result, Class<T> resultType) {
    if (resultType == null || resultType == Void.class) {
      return null;
    }
    try {
      return objectMapper.treeToValue(result, resultType);
    } catch (JsonProcessingException e) {
      throw new ConnectorException(
          "TELEGRAM_INVALID_RESPONSE", "Could not deserialize Telegram API result", e);
    }
  }

  private ConnectorException mapError(int status, TelegramApiResponse envelope) {
    String description = envelope != null ? envelope.description() : null;
    String message =
        description != null && !description.isBlank()
            ? description
            : "Telegram API request failed with HTTP " + status;

    if (status == 429) {
      return new ConnectorRetryExceptionBuilder()
          .errorCode("TELEGRAM_RATE_LIMITED")
          .message(message)
          .backoffDuration(retryAfter(envelope))
          .build();
    }
    if (status >= 500) {
      return new ConnectorRetryExceptionBuilder()
          .errorCode("TELEGRAM_SERVER_ERROR")
          .message(message)
          .backoffDuration(DEFAULT_SERVER_BACKOFF)
          .build();
    }
    return new ConnectorException("TELEGRAM_API_ERROR", message);
  }

  private static Duration retryAfter(TelegramApiResponse envelope) {
    if (envelope != null
        && envelope.parameters() != null
        && envelope.parameters().retryAfter() != null) {
      return Duration.ofSeconds(envelope.parameters().retryAfter());
    }
    return DEFAULT_RETRY_AFTER_FALLBACK;
  }

  private static ConnectorRetryException connectionError(Throwable cause) {
    return new ConnectorRetryExceptionBuilder()
        .errorCode("TELEGRAM_CONNECTION_ERROR")
        .message("Failed to connect to Telegram API")
        .cause(cause)
        .backoffDuration(DEFAULT_SERVER_BACKOFF)
        .build();
  }

  private static URI normalizeBaseUrl(URI baseUrl) {
    String base = baseUrl.toString();
    return URI.create(base.endsWith("/") ? base : base + "/");
  }
}
