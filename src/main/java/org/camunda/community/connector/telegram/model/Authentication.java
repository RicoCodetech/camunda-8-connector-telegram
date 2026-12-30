package org.camunda.community.connector.telegram.model;

import io.camunda.connector.generator.java.annotation.TemplateProperty;
import io.camunda.connector.generator.java.annotation.TemplateProperty.PropertyType;
import jakarta.validation.constraints.NotEmpty;

/**
 * Credentials for the Telegram Bot API.
 *
 * <p>The bot token is a secret: in the process model the user references it with
 * {@code {{secrets.TELEGRAM_BOT_TOKEN}}} and the connector runtime resolves it before this
 * object is bound. The connector only reads the resolved value and never logs or stores it.
 */
public record Authentication(
    @NotEmpty
    @TemplateProperty(
        group = "authentication",
        label = "Bot token",
        description =
            "Telegram bot token, referenced as a Camunda secret "
                + "(e.g. {{secrets.TELEGRAM_BOT_TOKEN}})",
        type = PropertyType.String)
    String token) {}
