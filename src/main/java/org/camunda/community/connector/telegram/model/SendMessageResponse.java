package org.camunda.community.connector.telegram.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Result of the {@code sendMessage} operation, mirroring the fields of the Telegram
 * {@code Message} that the connector exposes back to the process.
 *
 * <p>This is a wire-facing model: it is deserialized directly from Telegram's JSON, hence the
 * {@code snake_case} {@link JsonProperty} annotations and the tolerance of extra fields.
 *
 * @param messageId unique message identifier
 * @param date Unix timestamp (seconds since epoch) of when the message was sent
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record SendMessageResponse(
    @JsonProperty("message_id") Long messageId, @JsonProperty("date") Long date) {}
