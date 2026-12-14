package io.github.teggr.storybook.web;

public record AppConfig(String token, long maxImportBytes, boolean credentialsConfigured) {}