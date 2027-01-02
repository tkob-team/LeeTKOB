package com.leetkob.backend.auth;

import com.leetkob.backend.problem.ApiException;
import com.leetkob.backend.problem.ApiException.FieldError;
import com.leetkob.backend.problem.ProblemType;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Reads a small JSON object whose fields are all strings, as the auth contracts describe it. */
final class JsonRequest {

  private static final int MAX_BODY_BYTES = 4096;

  private final JsonNode root;

  private JsonRequest(JsonNode root) {
    this.root = root;
  }

  /** 415 for another media type; 400 for a body that is no object or has another field. */
  static JsonRequest read(HttpServletRequest request, JsonMapper json, Set<String> fields)
      throws IOException {
    checkContentType(request);
    byte[] bytes = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
    if (bytes.length > MAX_BODY_BYTES) {
      throw invalid("body", "Body must be at most " + MAX_BODY_BYTES + " bytes.");
    }
    JsonNode root;
    try {
      root =
          json.readTree(
              StandardCharsets.UTF_8
                  .newDecoder()
                  .onMalformedInput(CodingErrorAction.REPORT)
                  .onUnmappableCharacter(CodingErrorAction.REPORT)
                  .decode(ByteBuffer.wrap(bytes))
                  .toString());
    } catch (CharacterCodingException | JacksonException e) {
      throw invalid("body", "Body is not valid UTF-8 JSON.");
    }
    if (root == null || !root.isObject()) {
      throw invalid("body", "Body must be a single JSON object.");
    }
    for (String name : root.propertyNames()) {
      if (!fields.contains(name)) {
        throw invalid("body", "Unknown field.");
      }
    }
    return new JsonRequest(root);
  }

  String text(String field) {
    JsonNode value = root.get(field);
    if (value == null || !value.isString() || value.stringValue().isEmpty()) {
      throw invalid(field, "Required, must be a non-empty string.");
    }
    return value.stringValue();
  }

  static ApiException invalid(String field, String detail) {
    return new ApiException(
        ProblemType.INVALID_REQUEST,
        "The request is invalid.",
        List.of(new FieldError(field, detail)));
  }

  private static void checkContentType(HttpServletRequest request) {
    String header = request.getContentType();
    try {
      MediaType type = header == null ? null : MediaType.parseMediaType(header);
      if (MediaType.APPLICATION_JSON.equalsTypeAndSubtype(type)
          && (type.getCharset() == null || StandardCharsets.UTF_8.equals(type.getCharset()))) {
        return;
      }
    } catch (InvalidMediaTypeException e) {
      // Reported below like any other type.
    }
    throw new ApiException(
        ProblemType.UNSUPPORTED_MEDIA_TYPE, "Content-Type must be application/json (UTF-8).");
  }
}
