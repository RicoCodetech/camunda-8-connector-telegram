package org.camunda.community.connector.telegram.model;

import io.camunda.connector.generator.java.annotation.TemplateProperty;
import io.camunda.connector.generator.java.annotation.TemplateProperty.PropertyType;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;

/**
 * Input of the {@code sendMessage} operation, bound from the process variables.
 *
 * <p>This is the Camunda-facing model (camelCase); the connector translates it into the
 * Telegram wire format ({@code chat_id}, {@code parse_mode}, ...) before sending.
 */
public record SendMessageRequest(
    @NotEmpty
    @TemplateProperty(
        group = "message",
        label = "Chat ID",
        description = "Target chat: a numeric identifier, @username or @channelusername",
        type = PropertyType.String)
    String chatId,

    @NotEmpty
    @TemplateProperty(
        group = "message",
        label = "Text",
        description = "Message text; how it is formatted is controlled by Parse mode",
        type = PropertyType.Text)
    String text,

    @TemplateProperty(
        group = "message",
        label = "Parse mode",
        description = "How Telegram interprets the text: HTML, MarkdownV2 or Markdown (legacy)",
        optional = true)
    ParseMode parseMode,

    @TemplateProperty(
        group = "message",
        label = "Disable notification",
        description = "Sends the message silently (no sound) when set to true",
        optional = true)
    Boolean disableNotification,

    @Valid @NotNull Authentication authentication) {}
