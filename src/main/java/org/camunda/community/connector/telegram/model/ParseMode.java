package org.camunda.community.connector.telegram.model;

import io.camunda.connector.generator.java.annotation.DropdownItem;

/**
 * Formatting modes supported by the Telegram {@code sendMessage} method.
 *
 * <p>The wire value (what Telegram expects in {@code parse_mode}) does not always match the
 * Java constant name, so each constant carries the exact value via {@link #value()}. The
 * {@link DropdownItem} annotations give the process modeler a human-readable label; the
 * {@code value} stays equal to the constant name so that Jackson can bind the value back to the
 * enum.
 */
public enum ParseMode {
  @DropdownItem(label = "HTML")
  HTML("HTML"),

  @DropdownItem(label = "MarkdownV2")
  MARKDOWN_V2("MarkdownV2"),

  @DropdownItem(label = "Markdown (legacy)")
  MARKDOWN("Markdown");

  private final String value;

  ParseMode(String value) {
    this.value = value;
  }

  /** The exact value Telegram expects for {@code parse_mode}. */
  public String value() {
    return value;
  }
}
