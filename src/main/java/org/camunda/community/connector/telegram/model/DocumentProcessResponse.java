package org.camunda.community.connector.telegram.model;

public record DocumentProcessResponse(
    String fileName,
    String contentType,
    long size,
    String sha256,
    String strategy,
    int additionalDocumentCount) {}
