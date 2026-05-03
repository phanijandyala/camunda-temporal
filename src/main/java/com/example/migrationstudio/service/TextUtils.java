package com.example.migrationstudio.service;

import java.text.Normalizer;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

public final class TextUtils {
  private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^a-zA-Z0-9]+");

  private TextUtils() {
  }

  public static int clamp(int value, int min, int max) {
    return Math.min(max, Math.max(min, value));
  }

  public static double clamp(double value, double min, double max) {
    return Math.min(max, Math.max(min, value));
  }

  public static String slugify(String value) {
    if (value == null || value.isBlank()) {
      return "migration";
    }

    var normalized = Normalizer.normalize(value, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT)
        .replaceAll("[^a-z0-9]+", "-")
        .replaceAll("^-+|-+$", "");

    return normalized.isBlank() ? "migration" : normalized;
  }

  public static String toPascalCase(String value) {
    if (value == null || value.isBlank()) {
      return "Generated";
    }

    var parts = NON_ALPHANUMERIC.matcher(value.replaceAll("([a-z0-9])([A-Z])", "$1 $2"))
        .replaceAll(" ")
        .trim()
        .split("\\s+");

    var builder = new StringBuilder();
    for (var part : parts) {
      if (part.isBlank()) {
        continue;
      }
      builder.append(Character.toUpperCase(part.charAt(0)));
      if (part.length() > 1) {
        builder.append(part.substring(1));
      }
    }

    return builder.isEmpty() ? "Generated" : builder.toString();
  }

  public static String toCamelCase(String value) {
    var pascal = toPascalCase(value);
    return Character.toLowerCase(pascal.charAt(0)) + pascal.substring(1);
  }

  public static String lastSegment(String value) {
    if (value == null || value.isBlank()) {
      return "";
    }

    var segments = value.split("\\.");
    return segments[segments.length - 1].replaceAll("[^\\w$]", "");
  }

  public static String stripNamespace(String value) {
    if (value == null) {
      return "";
    }
    var index = value.indexOf(':');
    return index >= 0 ? value.substring(index + 1) : value;
  }

  public static <T> List<T> uniqueList(Collection<T> values) {
    Set<T> ordered = new LinkedHashSet<>();
    for (var value : values) {
      if (value == null) {
        continue;
      }
      if (value instanceof String stringValue && stringValue.isBlank()) {
        continue;
      }
      ordered.add(value);
    }
    return List.copyOf(ordered);
  }
}

